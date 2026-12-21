"""One writer per new training run. Use RunRecorder.online() on rank zero or omit run for local-only tests."""
import json
import math
import os
import subprocess
import tempfile
import warnings
from pathlib import Path


def validate_preflight(report):
    """Only the displayable subset belongs here, never a full training config."""
    if not isinstance(report, dict):
        raise ValueError("Expected a preflight object")
    required = {"objective", "duration", "metrics"}
    allowed = required | {"dataset", "environment", "method", "resources", "evaluation", "notes"}
    if not required <= report.keys() or not {"dataset", "environment"} & report.keys() or report.keys() - allowed:
        raise ValueError("Supply objective, duration, metrics and dataset or environment")
    metrics = report["metrics"]
    if not isinstance(metrics, dict) or not 1 <= len(metrics) <= 32:
        raise ValueError("Expected a mapping of metric keys to definitions")
    for name, value in [*report.items(), *metrics.items()]:
        if not isinstance(name, str) or not name.strip() or len(name) > 128:
            raise ValueError("Invalid preflight key")
        if value is not metrics and (not isinstance(value, str) or not value.strip() or len(value) > 2000):
            raise ValueError("Expected nonempty preflight text up to 2000 characters")
    if len(json.dumps(report, ensure_ascii=False).encode()) > 32768:
        raise ValueError("Keep preflight within 32 KiB")
    return report


def register_plan(*, project, run_id, task, seed, preflight):
    """Register before submission without touching the queue's output directory."""
    for part in (project, run_id):
        if not isinstance(part, str) or not part or part.startswith((".", "_")) or Path(part).name != part or "\\" in part:
            raise ValueError("Expected a single visible directory name")
    preflight = validate_preflight(preflight)
    base = Path.home() / ".config/claude-link/plans"
    root = base / project / run_id
    root.mkdir(parents=True, exist_ok=True, mode=0o700)
    path = root / "run.json"
    data = dict(schema="claude-link/v1", project=project, run_id=run_id, task=task,
                seed=seed, preflight=preflight, videos=[])
    encoded = json.dumps(data, ensure_ascii=False, allow_nan=False, indent=2) + "\n"
    with tempfile.NamedTemporaryFile(dir=root, mode="w", encoding="utf8", delete=False) as tmp:
        tmp.write(encoded)
    try:
        if os.name == "nt":
            os.rename(tmp.name, path)  # Windows rejects a pre-existing destination.
        else:
            os.link(tmp.name, path)  # Atomic create, never replace a previous plan.
    finally:
        Path(tmp.name).unlink(missing_ok=True)
    return path


def _open_swanlab(root, project):
    import swanlab
    # Avoid collecting source, environment, host data and terminal output.
    settings = swanlab.Settings(
        interactive=False, terminal={"proxy_type": "none"},
        probe={key: False for key in ("git", "runtime", "hardware", "requirements",
                                      "conda", "swanlab", "monitor")})
    return swanlab.init(project=project, name=root.name, public=False,
                        mode="online", on_online_error="offline",
                        log_dir=str(root / "swanlog"), settings=settings)


class _SwanLabWorker:
    """Use an explicitly configured SDK interpreter without modifying training dependencies."""
    def __init__(self, interpreter, root, project):
        import socket
        self.sock, child = socket.socketpair()
        self.sock.settimeout(30)
        self.stream = self.sock.makefile("rb")
        with child:
            self.proc = subprocess.Popen(
                [str(interpreter), "-I", str(Path(__file__).resolve()), "--swanlab", str(child.fileno())],
                pass_fds=(child.fileno(),), stdin=subprocess.DEVNULL,
                env={**os.environ, "CUDA_VISIBLE_DEVICES": ""})
        self.mode, self.id, self.url = self._call(root=str(root), project=project)

    def _close(self):
        self.stream.close()
        self.sock.close()
        try:
            self.proc.wait(timeout=3)
        except subprocess.TimeoutExpired:
            self.proc.kill()
            self.proc.wait()

    def _call(self, **request):
        try:
            self.sock.sendall(json.dumps(request, allow_nan=False).encode() + b"\n")
            return json.loads(self.stream.readline(8192))
        except Exception:
            self._close()
            raise

    def log(self, row, step):
        self._call(row=row, step=step)

    def video(self, path, title, step):
        self._call(video=str(path), title=title, step=step)

    def finish(self, state):
        self.sock.settimeout(90)
        self._call(finish=state)
        self._close()


def _serve_swanlab(fd):
    import socket
    import swanlab
    with socket.socket(fileno=fd) as channel, channel.makefile("rb") as stream:
        init = json.loads(stream.readline())
        run = _open_swanlab(Path(init["root"]), init["project"])
        url = run.url if run.mode == "online" else None
        channel.sendall(json.dumps([run.mode, run.id, url]).encode() + b"\n")
        for line in stream:
            msg = json.loads(line)
            if "finish" in msg:
                run.finish(state=msg["finish"])
                channel.sendall(b"true\n")
                return
            if "video" in msg:
                msg["row"] = {"eval/policy_video": swanlab.Video(msg["video"], format="mp4", caption=msg["title"])}
            run.log(msg["row"], step=msg["step"])
            channel.sendall(b"true\n")
        run.finish(state="crashed")


class RunRecorder:
    @classmethod
    def online(cls, root, *, project, task, seed, preflight=None):
        """Open a new private run. Validate the output directory before contacting the SDK."""
        writer = cls(root, project=project, task=task, seed=seed, preflight=preflight)
        try:
            interpreter = Path.home() / ".config/claude-link/swanlab-python"
            if os.name == "posix" and interpreter.is_file():
                run = _SwanLabWorker(interpreter, writer.root, project)
            else:
                run = _open_swanlab(writer.root, project)
        except Exception as exc:
            writer._failed("init", exc)
        else:
            writer._attach(run)
        return writer

    def _failed(self, stage, exc):
        self.meta["swanlab_mode"] = "degraded"
        self._save()
        warnings.warn(f"SwanLab {stage} failed ({type(exc).__name__}). Check metrics.jsonl before retrying.",
                      RuntimeWarning, stacklevel=2)

    def _attach(self, run):
        self.run = run
        mode = run.mode
        self.meta["swanlab_mode"] = mode
        if mode == "online":
            self.meta["swanlab_run_id"] = run.id
            self.meta["swanlab_url"] = run.url
        else:
            warnings.warn("SwanLab is offline. Local metrics remain available.", RuntimeWarning)
        self._save()

    def __enter__(self):
        return self

    def __exit__(self, kind, exc, traceback):
        self.finish("crashed" if kind else "success")

    def finish(self, state="success"):
        run, self.run = self.run, None
        if run is not None:
            try:
                run.finish(state=state)
            except Exception as exc:
                self._failed("finish", exc)

    def __init__(self, root, *, project, task, seed, run=None, preflight=None):
        self.root = Path(root).resolve()
        self.root.mkdir(exist_ok=True, parents=True)
        self.run = run
        self.meta = {"schema":"claude-link/v1", "project":project, "task":task,
                     "seed":seed, "run_id":self.root.name, "videos":[]}
        if any((self.root / f).exists() for f in ("run.json","metrics.jsonl","rollouts.jsonl")):
            raise FileExistsError("Existing run. Use a new run ID or implement explicit resume.")
        if preflight is None:
            plan = Path.home() / ".config/claude-link/plans" / str(project) / self.root.name / "run.json"
            if project and Path(str(project)).name == project and project != ".." and plan.is_file():
                record = json.loads(plan.read_text(encoding="utf8"))
                if all(record.get(k) == self.meta[k] for k in ("project", "run_id", "task", "seed")):
                    preflight = record.get("preflight")
        if preflight is not None:
            self.meta["preflight"] = validate_preflight(preflight)
        if run is not None:
            self._attach(run)
        else:
            self._save()

    def _save(self):
        tmp = self.root / "run.json.tmp"
        tmp.write_text(json.dumps(self.meta,ensure_ascii=False,allow_nan=False,indent=2)+"\n", encoding="utf8")
        os.replace(tmp,self.root/"run.json")

    def _append(self, name, step, row):
        if type(step) is not int or not 0 <= step < 2**53 or "step" in row:
            raise ValueError("Supply the actual non-negative update step once")
        record = {"step":step, **row}
        data = json.dumps(record,ensure_ascii=False,allow_nan=False)
        with (self.root/name).open("a",encoding="utf8") as stream:
            stream.write(data+"\n")
        return record

    def metrics(self, step, scalars):
        if not scalars or any(not isinstance(k,str) or not k.strip() or k.startswith("_")
                              or type(v) not in (int,float) or not math.isfinite(v) for k,v in scalars.items()):
            raise ValueError("Log only finite scalar values with named keys")
        self._append("metrics.jsonl", step, scalars)
        if self.run is not None:
            try:
                self.run.log(dict(scalars), step=step)
            except Exception as exc:
                self._failed("log", exc)

    def rollout(self, step, *, sample_id, prompt, response, **fields):
        if not sample_id or not isinstance(prompt,str) or not isinstance(response,str):
            raise ValueError("Expected stable sample ID, prompt and response")
        self._append("rollouts.jsonl",step,dict(sample_id=sample_id,prompt=prompt,response=response,**fields))

    def video(self, step, *, episode_id, file, title, metrics, publish_media=False):
        if type(step) is not int or not 0 <= step < 2**53:
            raise ValueError("Invalid training step")
        path = (self.root/file).resolve()
        relative = path.relative_to(self.root).as_posix()
        if path.suffix.lower() != ".mp4" or not path.is_file() or not path.stat().st_size:
            raise ValueError("Expected a complete MP4 within the run directory")
        for old in self.meta["videos"]:
            if old["file"] == relative or (old["step"],old["episode_id"]) == (step,episode_id):
                raise ValueError("Repeated episode or file")
        info = json.loads(subprocess.check_output([
            "ffprobe","-v","error","-select_streams","v:0","-show_entries",
            "stream=codec_name,pix_fmt,avg_frame_rate:format=duration","-of","json",str(path)
        ],timeout=20))
        track = info["streams"][0]
        if (track["codec_name"],track["pix_fmt"]) != ("h264","yuv420p"):
            raise ValueError("Expected H.264 / yuv420p")
        num,den = map(int, track["avg_frame_rate"].split("/"))
        video = dict(step=step, episode_id=episode_id, file=relative, title=title, metrics=metrics,
                     fps=num/den, duration_s=float(info["format"]["duration"]))
        json.dumps(video,allow_nan=False)
        self.meta["videos"].append(video)
        self._save()
        if publish_media and self.run is not None:
            if isinstance(self.run, _SwanLabWorker):
                return self.run.video(path, title, step)
            import swanlab
            self.run.log({"eval/policy_video": swanlab.Video(str(path), format="mp4", caption=title)}, step=step)


if __name__ == "__main__":
    import sys
    if len(sys.argv) == 3 and sys.argv[1] == "--swanlab":
        _serve_swanlab(int(sys.argv[2]))
