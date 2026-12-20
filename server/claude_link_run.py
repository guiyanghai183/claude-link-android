"""One writer per new training run. Pass a live wandb.Run, or None when offline."""
import json
import math
import os
import subprocess
import tempfile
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


class RunRecorder:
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
            self.meta["wandb_run_id"] = run.id
            if run.url:
                self.meta["wandb_url"] = run.url
            run.define_metric("step")
            run.define_metric("*", step_metric="step")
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
        record = self._append("metrics.jsonl",step,scalars)
        if self.run is not None:
            # Use a custom x-axis. Late evaluations can refer to earlier weights.
            self.run.log(record)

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
            import wandb
            self.run.log({"step":step, "eval/policy_video":wandb.Video(str(path),format="mp4",caption=title)})
