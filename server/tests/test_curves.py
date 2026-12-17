import http.client
import json
import sys
import tempfile
import threading
import unittest
from pathlib import Path
from urllib.parse import urlencode
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import mobile_claude_server as bridge


class CurveTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)

    def parse(self, name, data):
        path = self.root / name
        path.write_text(data, encoding="utf-8")
        return bridge.experiment_curves(path)

    def test_csv_nonuniform_step_and_empty_columns(self):
        result = self.parse("progress.csv", '\ufeffStep,"train/loss",reward\n0,3,\n30,NaN,4\n32,2,inf')
        loss, reward = result["series"]
        self.assertEqual(loss["points"], [[0, 3], [32, 2]])
        self.assertEqual(reward["points"], [[30, 4]])
        json.dumps(result, allow_nan=False)

    def test_partial_line_and_nested_jsonl(self):
        result = self.parse("metrics.jsonl", '{"global_step":2,"train":{"loss":4},"ok":true}\n{"global')
        self.assertEqual(result["series"], [{"name":"train/loss","axis":"global_step","count":1,"points":[[2,4]]}])

    def test_trainer_state_arrays_and_tensorboard_export(self):
        for data in ['{"log_history":[{"step":12,"loss":0.1}]}',
                     '{"step":[12],"loss":[0.1]}', '[[12345,12,0.1]]']:
            series = self.parse("x.json", data)["series"]
            self.assertEqual(series[0]["points"], [[12,0.1]])

    def test_unstructured_log_and_row_axis(self):
        data = self.parse("x.log", "reward=-1e-3\nloss: 3.2 reward: 2\n")
        self.assertEqual(data["series"][0]["points"], [[1,-.001],[2,2]])
        self.assertEqual(data["series"][0]["axis"], "记录序号")

    def test_peak_preserving_sampling(self):
        points = [[x, 0] for x in range(10000)]
        points[456][1] = 7
        points[457][1] = -8
        sample = bridge._sample_curve(points)
        self.assertLessEqual(len(sample), 720)
        self.assertEqual(sample, sorted(sample))
        for i in [0,456,457,9999]:
            self.assertIn(points[i], sample)

    def test_tsv_tail_keeps_header_and_latest(self):
        with patch.object(bridge,"CURVE_BYTES",30):
            data = self.parse("a.tsv","step\tmetric\n" + "".join(f"{i}\t{i}\n" for i in range(40)))
        self.assertTrue(data["note"])
        self.assertEqual(data["series"][0]["points"][-1], [39,39])

    def test_empty_and_non_log(self):
        self.assertFalse(self.parse("empty.csv","a,b\n")["series"])
        with self.assertRaises(ValueError):
            self.parse("video.mp4","data")

    def test_http_result_and_missing_file(self):
        path = self.root / "实验 1+2.csv"
        path.write_text("step,loss\n100,0.89\n", encoding="utf-8")
        state = bridge.ServiceState(self.root / "db", claude_command="false")
        self.addCleanup(state.close)
        with bridge.BridgeServer(("127.0.0.1",0),state) as server:
            thread = threading.Thread(target=server.serve_forever,daemon=True)
            thread.start()
            try:
                for source, code in [(path,200),(self.root/"missing.csv",404)]:
                    conn = http.client.HTTPConnection(*server.server_address,timeout=5)
                    conn.request("GET","/v1/files/curves?" + urlencode({"path":str(source)}))
                    reply = conn.getresponse()
                    body = json.loads(reply.read())
                    conn.close()
                    self.assertEqual(reply.status,code,body)
                    if code == 200:
                        self.assertEqual(body["series"][0]["points"], [[100,.89]])
            finally:
                server.shutdown()
                thread.join(timeout=2)

    def test_packaged_bridge_matches(self):
        repo = Path(__file__).resolve().parents[2]
        self.assertEqual((repo/"server/mobile_claude_server.py").read_bytes(),
                         (repo/"android/app/src/main/res/raw/mobile_claude_server.py").read_bytes())
