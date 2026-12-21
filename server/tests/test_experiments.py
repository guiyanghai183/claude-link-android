import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import mobile_claude_server as bridge


class ExperimentTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name) / "run 1"
        self.root.mkdir()

    def write(self, name, data):
        path = self.root / name
        path.parent.mkdir(exist_ok=True, parents=True)
        path.write_text(data if isinstance(data, str) else json.dumps(data), encoding="utf8")
        return path

    def test_manifest_and_sparse_metrics(self):
        self.write("run.json", {"schema": "claude-link/v1", "project": "demo", "task": "text",
                                "seed": 0, "swanlab_url": "https://swanlab.cn/@team/project/runs/example"})
        self.write("metrics.jsonl", '{"step":10,"eval/acc":0.8}\n{"step":0,"eval/acc":0}\n'
                   '{"step":10,"train/loss":0.1}\n{"step":10,"eval/acc":0.9}\n{"step":4')
        self.write("rollouts.jsonl", '{"sample_id":"q1","step":10,"prompt":"问","response":"答","reward":1}')
        self.write("examples.jsonl", '{"step":10,"question":"ignored"}')
        with patch.object(bridge, "_experiment_roots", return_value=[(self.root.parent, "fallback", "RAM")]*2):
            [run] = bridge.experiment_index()["runs"]
        self.assertEqual((run["project"], run["seed"], run["source"]), ("demo", "0", "RAM"))
        self.assertEqual(bridge.experiment_index(self.root)["runs"][0]["name"], "run 1")
        body = bridge.experiment_run(self.root)
        self.assertTrue(body["swanlab"])
        self.assertEqual(body["series"][0]["points"], [[0, 0], [10, .9]])
        self.assertEqual(body["series"][1]["points"], [[10, .1]])
        [sample] = body["samples"]
        self.assertEqual((sample["prompt"],sample["response"],sample["scores"]),("问","答",{"reward":1}))

    def test_old_text_and_evidence(self):
        self.write("metrics.jsonl", '{"step":100,"train/loss":0.5}')
        self.write("examples.jsonl", '{"step":0,"question":"Q","response":"A"}\n'
                   '{"step":100,"question":"Q","response":"B","evidence":{"tool":"yes"}}\n')
        self.write("baseline.json", [{"question":"Q","response":"old"},{"id":"numeric","loss":.2}])
        self.write("final.json", [{"question":"other","response":"C"}])
        self.write("swanlab-run.json", {"url":"https://swanlab.cn/@team/exp/runs/example"})
        body = bridge.experiment_run(self.root)
        self.assertEqual(body["swanlab"],"https://swanlab.cn/@team/exp/runs/example")
        a,b,c = body["samples"]
        self.assertEqual(a["id"], b["id"])
        self.assertEqual(c["step"], 100)
        self.assertEqual(json.loads(b["evidence"]),{"tool":"yes"})

    def test_ppo_only_with_chronological_eval_clips(self):
        self.write("progress.jsonl", '{"stage":"init","completed":3,"mean_reward":55}\n'
                   '{"stage":"PPO","completed":6,"steps":1600,"mean_reward":2,"loss":{"value":0.25}}\n'
                   '{"stage":"render","completed":1,"mean_reward":99}')
        self.write("swanlab-run.json", {"videos":[{"iteration":6,"file":"policy.mp4"},
                                               {"iteration":3,"file":"clips/iter-0003/policy.mp4"}]})
        for prefix,score in [("",.8),("clips/iter-0003/",.4)]:
            self.write(prefix+"metrics.json",{"completion_fraction":score,"fell":False})
            self.write(prefix+"policy.mp4","fixture")
        body = bridge.experiment_run(self.root)
        self.assertEqual([x["step"] for x in body["videos"]],[3,6])
        self.assertFalse(body["videos"][0]["metrics"]["fell"])
        metrics = {s["name"]:s["points"] for s in body["series"]}
        self.assertEqual(metrics["train/mean_reward"], [[6,2]])
        self.assertEqual(metrics["loss/value"], [[6,.25]])
        self.assertEqual(metrics["eval/completion_fraction"], [[3,.4],[6,.8]])

    def test_invalid_video_paths_are_not_exposed(self):
        outside = self.root.parent / "outside.mp4"
        outside.write_bytes(b"secret")
        self.write("run.json", {"schema":"claude-link/v1","swanlab_url":"https://swanlab.cn.example.org/x/y/runs/abc",
                                "videos":[{"step":3,"file":name} for name in
                                          ("../outside.mp4",str(outside),"absent.mp4","data.txt")]})
        self.write("data.txt","not a video")
        body = bridge.experiment_run(self.root)
        self.assertFalse(body["videos"])
        self.assertFalse(body["swanlab"])
        self.assertTrue(body["note"])

    def test_unrelated_files_not_indexed(self):
        self.write("config.json",{"token":"not for display"})
        self.write("unrelated.json",{"loss":.25})
        self.assertFalse(bridge.experiment_index(self.root.parent)["runs"])

    def test_two_videos_same_step_keep_scores_separate(self):
        self.write("run.json", {"schema":"claude-link/v1","videos":[
            {"step":10,"file":name,"metrics":{"reward":value}} for name,value in [("a.mp4",1),("b.mp4",3)]]})
        for name in ("a.mp4", "b.mp4"):
            self.write(name,"fixture")
        self.write("metrics.jsonl",'{"step":10,"eval/reward":2}')
        body = bridge.experiment_run(self.root)
        self.assertEqual([v["metrics"]["reward"] for v in body["videos"]], [1,3])
        self.assertEqual(body["series"][0]["points"], [[10,2]])

    def test_does_not_invent_mean_for_multiple_clips(self):
        self.write("run.json", {"schema":"claude-link/v1","videos":[
            {"step":10,"file":name,"metrics":{"reward":value}} for name,value in [("a.mp4",1),("b.mp4",3)]]})
        for name in ("a.mp4", "b.mp4"):
            self.write(name,"fixture")
        body = bridge.experiment_run(self.root)
        self.assertEqual(len(body["videos"]),2)
        self.assertFalse(body["series"])

    def test_writer_and_generic_discovery_accept_new_project(self):
        from claude_link_run import RunRecorder
        from unittest.mock import Mock
        fake = Mock(mode="online", id="demo", url="https://swanlab.cn/@team/example/runs/demo")
        home = self.root.parent
        cfg = home / ".config/claude-link/experiments.json"
        cfg.parent.mkdir(parents=True)
        cfg.write_text(json.dumps({"roots":[{"path":str(self.root),"layout":"projects"}]}))
        run = self.root / "new-project" / "seed-7"
        writer = RunRecorder(run,project="new-project",task="demo",seed=7,run=fake)
        writer.metrics(25,{"train/loss":0.25})
        writer.rollout(25,sample_id="x",prompt="input",response="output")
        row = json.loads((run/"metrics.jsonl").read_text())
        step = row.pop("step")
        fake.log.assert_called_once_with(row, step=step)
        self.assertEqual(json.loads((run/"run.json").read_text())["swanlab_run_id"], "demo")
        with patch.object(bridge.Path,"home",return_value=home):
            [found] = bridge.experiment_index()["runs"]
            detail = bridge.experiment_run(Path(found["path"]))
        self.assertEqual(found["project"],"new-project")
        self.assertEqual(detail["metricSource"],"projection")
        self.assertEqual(detail["samples"][0]["response"],"output")
        self.assertEqual(detail["series"][0]["points"],[[25,.25]])
        with self.assertRaises(FileExistsError):
            RunRecorder(run,project="new-project",task="demo",seed=7)
        with self.assertRaises(ValueError):
            writer.metrics(26,{"train/loss":float("nan")})

    def test_offline_never_accesses_url(self):
        from claude_link_run import RunRecorder
        class Offline:
            mode = "offline"
            def log(self, row, step):
                raise ConnectionError()
            def finish(self, state):
                self.state = state
        sdk = Offline()
        with self.assertWarns(RuntimeWarning):
            with RunRecorder(self.root, project="p", task="t", seed=0, run=sdk) as w:
                w.metrics(12, {"train/loss": 2})
        self.assertEqual(sdk.state, "success")
        result = bridge.experiment_run(self.root)
        self.assertEqual(result["series"][0]["points"], [[12, 2]])
        self.assertFalse(result["swanlab"])
        self.assertIn("SwanLab", result["note"])

    def test_unavailable_sdk_and_local_first(self):
        from claude_link_run import RunRecorder
        with patch.object(Path, "home", return_value=self.root.parent), \
                patch("claude_link_run._open_swanlab", side_effect=ImportError()), self.assertWarns(RuntimeWarning):
            with RunRecorder.online(self.root, project="p", task="t", seed=0) as w:
                w.metrics(0, {"eval/score": 1})
        self.assertEqual(bridge.experiment_run(self.root)["series"][0]["points"], [[0, 1]])

    def test_online_link_in_both_views_and_reject_mismatched_id(self):
        url = "https://swanlab.cn/@team/项目-1/runs/abc"
        meta = {"schema":"claude-link/v1", "swanlab_url": url, "swanlab_run_id":"abc"}
        self.write("run.json", meta)
        self.write("metrics.jsonl", '{"step":0,"eval/score":1}')
        for view in ("curves", "results"):
            self.assertEqual(bridge.experiment_run(self.root, view)["swanlab"], url)
        self.write("run.json", dict(meta, swanlab_run_id="other"))
        self.assertFalse(bridge.experiment_run(self.root)["swanlab"])

    def test_plan_before_submission_and_automatic_binding(self):
        from claude_link_run import RunRecorder, register_plan
        import time
        home = self.root.parent
        config = home / ".config/claude-link/experiments.json"
        config.parent.mkdir(parents=True)
        runs = home / "runs"
        config.write_text(json.dumps({"roots": [{"path":str(runs),"layout":"projects"}]}))
        plan = {"objective":"test", "metrics":{"eval/acc":"higher is better"},
                "duration":"15 min", "dataset":"evaluation split"}
        args = dict(project="demo", run_id="test", task="eval", seed=0, preflight=plan)
        def snapshot():
            index = catalog.read(refresh=True)
            for _ in range(200):
                if not index["pending"]:
                    return index["runs"]
                time.sleep(.01)
                index = catalog.read()
            self.fail("catalog still scanning")
        with patch.object(bridge.Path, "home", return_value=home):
            catalog = bridge.ExperimentCatalog()
            path = register_plan(**args)
            self.assertFalse(runs.exists())
            with self.assertRaises(FileExistsError):
                register_plan(**args)
            [pending] = snapshot()
            self.assertTrue(pending["planned"])
            self.assertEqual(bridge.experiment_run(path.parent, "report")["preflight"], plan)
            root = runs / "demo" / "test"
            writer = RunRecorder(root, project="demo", task="eval", seed=0)
            self.assertEqual(writer.meta["preflight"], plan)
            [actual] = snapshot()
            self.assertTrue(actual["report"])
            self.assertFalse(actual["planned"])
            self.assertEqual(actual["path"], str(root.resolve()))
            with patch.object(bridge, "experiment_index", side_effect=AssertionError):
                self.assertEqual(catalog.read()["runs"], [actual])
            legacy = dict(writer.meta)
            legacy.pop("preflight")
            self.assertEqual(bridge._preflight(legacy), plan)
            self.assertIsNone(bridge._preflight(dict(legacy, seed=42)))
            self.assertIsNone(bridge._preflight(dict(legacy, project="..")))
            other = RunRecorder(runs / "other" / "test", project="other", task="eval", seed=0)
            self.assertNotIn("preflight", other.meta)

    def test_split_payloads_match_full_and_skip_unneeded_logs(self):
        from claude_link_run import RunRecorder
        plan = {"objective":"generalization", "duration":"TBD", "environment":"board",
                "metrics":{"eval/acc":"accuracy"}}
        writer = RunRecorder(self.root, project="demo", task="test", seed=1, preflight=plan)
        writer.metrics(12, {"eval/acc":0.75})
        writer.rollout(12, sample_id="one", prompt="Q", response="A")
        full = bridge.experiment_run(self.root)
        with patch.object(bridge, "_run_samples", side_effect=AssertionError):
            chart = bridge.experiment_run(self.root, "curves")
        with patch.object(bridge, "_run_rows", side_effect=AssertionError):
            results = bridge.experiment_run(self.root, "results")
        self.assertEqual(chart["series"], full["series"])
        self.assertEqual(results["samples"], full["samples"])
        self.assertTrue(chart["hasText"] and results["hasCurves"])
        self.assertFalse(chart["samples"] or results["series"])
        self.assertEqual(chart["preflight"], plan)
        self.assertEqual(results["preflight"], plan)

    def test_private_fields_and_invalid_plans(self):
        from claude_link_run import validate_preflight, register_plan
        report = {"objective":"demo", "secret":"redacted", "metrics":{"x":{}}}
        with self.assertRaises(ValueError):
            validate_preflight(report)
        with self.assertRaises(ValueError):
            register_plan(project="..",run_id="test",task="x",seed=0,preflight=report)
        self.write("run.json", {"schema":"claude-link/v1", "preflight":report})
        safe = bridge.experiment_run(self.root, "report")
        self.assertNotIn("redacted", json.dumps(safe))
        self.assertEqual(safe["preflight"]["metrics"], {})

    def test_copy_names_are_not_shortened_to_display_width(self):
        raw = {"project": "p" * 140, "task": "实验" * 65, "run_id": "r" * 210}
        self.write("run.json", {"schema": "claude-link/v1", **raw})
        [row] = bridge.experiment_index(self.root)["runs"]
        self.assertEqual((row["project"], row["task"], row["name"]),
                         (raw["project"], raw["task"], raw["run_id"]))
