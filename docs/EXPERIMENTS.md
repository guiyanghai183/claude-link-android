# 在手机上查看训练曲线与评估结果

连接 SSH 服务器，切到“曲线”或“结果”。这两个入口会保留同一次运行和选中的训练步。选择指标卡片可切换大图，左右滑动读取数值。点“查看最近的评估结果”打开最接近的实测评估。若距离相同，选择较早一步。没有插值，也不会自动拉取 SwanLab 云端数据。

结果页可以切换视频、选择评估步、按题目搜索和对照同题早期回答。只有样本 ID 与题目都相同时才对照。点击 SwanLab 链接会打开该运行的页面，可能需要登录。右上角“文件”保留原先的文件浏览、图片和日志预览。

## 实验前报告

在「曲线」或「结果」中按项目选择运行，点击「实验前报告」展开。曲线页中已记录的指标可直接跳到对应图表。没有实测数据时只显示计划。未登记计划的旧运行仍可查看原有产物。

先登记计划，再由实际运行的记录器保存报告。下面的数据、时间和指标只演示格式。

```python
from claude_link_run import register_plan, RunRecorder

report = {
    "objective": "检验数据增强能否提高验证集准确率，与不增强的基线比较。",
    "duration": "约 25–35 分钟，按短测吞吐外推，含验证，不含排队。",
    "dataset": "示例数据 v1，训练集 1 万张，验证集 2 千张，按样本 ID 划分。",
    "environment": "固定验证集和预处理，两个配置使用相同种子。",
    "method": "保持优化器与训练步数一致，只调整数据增强。",
    "resources": "单卡，最多 1000 步",
    "metrics": {"eval/acc": "验证集 Top-1 准确率，0–1，越高越好。",
                "train/loss": "训练集交叉熵，按批次取均值，越低越好。"},
    "evaluation": "每 100 步验证，比较最终准确率。",
}
# 仅在提交前执行一次
register_plan(project="demo", run_id="aug-s7", task="分类", seed=7, preflight=report)

# 实际作业启动后使用队列分配的 root，目录名为 aug-s7
with RunRecorder.online(root, project="demo", task="分类", seed=7) as recorder:
    recorder.metrics(step, {"train/loss": float(loss)})
```

计划存放在 SSH 用户的 `~/.config/claude-link/plans/<project>/<run_id>/run.json`，不会占用训练目录。启动后记录器将报告复制到该次运行的 `run.json`，也可显式传入 `preflight=report`。旧记录器若未内嵌，服务器按 project、run_id、task、seed 匹配。运行出现后，同一计划在列表中自动合并。RAM 与归档的两份实际运行仍分别显示。计划条目不代表作业已提交。

报告只包含可展示的字段。objective、duration、metrics 和 dataset 或 environment 必填。可另填 method、resources、evaluation、notes。文本最长 2000 字，指标 1–32 项，总大小不超过 32 KiB。指标键与 SwanLab 和本地标量一致。仅在已获授权时将同一份报告写入 SwanLab config。离线查看无需连接 SwanLab。

## 加载与刷新

配置的存储目录分批返回，归档未读完时可先进入已出现的运行。列表在服务器缓存 20 秒，手机按连接和路径在内存短暂复用最近的页面，10 秒后重开会刷新。点击刷新可主动更新。曲线页省去文本样本，标准结果页跳过曲线解析，较大的响应协商使用 gzip。点「查看最近的评估结果」后，视频与文本分别按所选训练步匹配最近的真实记录。

## 手机曲线

- 点击指标卡片切换大图。单指横向滑动读取实际步数和值，纵向滑动滚动页面。
- 点“全屏”扩大绘图区，双指缩放或平移。也可点加减按钮以所选位置为中心缩放，左右箭头逐点查看。“全程”恢复全局范围并回到最新值。
- 坐标刻度按可用空间与文字宽度精简。缩放后的纵轴使用可见范围，卡片底部的最高、最低和最新统计仍覆盖整个已读取的序列。

## 发现运行目录

默认扫描 `~/results/` 和 `~/projects/<project>/results/` 的直接子目录。也可在手机“文件”里打开目标目录，点“识别当前目录中的实验”。针对有临时工作区、挂载盘或多个项目的主机，在 SSH 用户的 `~/.config/claude-link/experiments.json` 中配置根目录列表。配置存在时使用该列表替代默认扫描。以下为示例路径。

```json
{"roots":[{"project":"demo","path":"/srv/example/results","source":"归档视图"},{"project":"demo","path":"/dev/shm/example/runs","source":"RAM"}]}
```

同一实验的两份拷贝分开标注来源。来源标签由配置提供，不代表已完成持久化验证。

## 一次配置，自动识别项目

两种布局可用于一整个存储卷。配置一次后，同一布局中的新项目不需要修改 App 或添加单独的项目映射。下列路径是示例。

```json
{
  "roots": [
    {"path":"/srv/runs","layout":"projects","source":"工作区"},
    {"path":"/srv/stored","layout":"projects/results","source":"归档视图"}
  ]
}
```

第一种会查找 `/srv/runs/<项目>/<run>`，第二种查找 `/srv/stored/<项目>/results/<run>`。把下面的接口约束放到服务器用户的全局 AGENTS.md。让写训练代码的 AI 复用[参考记录器](../server/claude_link_run.py)，或实现同一份契约。既有项目只要输出格式一致就不必引入额外依赖。

```python
from claude_link_run import RunRecorder

# root 是本次运行的输出目录，只有 rank 0 执行
with RunRecorder.online(root, project=project, task=task, seed=seed) as recorder:
    recorder.metrics(step, {"train/loss": float(loss)})
    recorder.rollout(step, sample_id=sample_id, prompt=prompt, response=response)
    # 视频写完后登记，需有 ffprobe。
    recorder.video(step, episode_id=episode_id, file=relative_mp4, title=title, metrics=scores)
```

只调用适用的方法。记录器面向全新运行，遇到已有清单或指标会拒绝覆盖。把同一个标量对象交给本地文件和 SwanLab，避免重复调用 run.log。SwanLab 使用 run.log(scalars, step=step) 以适配异步评估，App 直接读取同名指标。

### SwanLab 在线记录

在训练的 Python 环境中安装并登录 SwanLab（验证版本 0.10.7）。Linux 也可以将 `~/.config/claude-link/swanlab-python` 链接到已安装并登录 SDK 的 Python 解释器。记录器会优先在独立的 CPU 进程中调用它，不改变训练依赖。密钥只保留在服务器端。

每次新实验由 rank 0 使用 `RunRecorder.online`。已由项目初始化时，可传入 `RunRecorder(..., run=run)` 复用已有 SwanLab 实例。使用上下文管理器或在结束时调用 `finish()`。单元测试只需 `RunRecorder(...)`。续训应明确恢复已有 ID 及本地写入位置，不能用新建接口覆盖旧目录。

默认新建私有项目，只传递标量及必要的实验标识，禁用终端采集和环境探测。媒体只在显式传入 `publish_media=True` 时上传。初始化失败、离线或上报异常时仍保留本地记录。打开云端链接仅用于查看，核验需按真实 step 比较云端历史与本地值。可用 `Api().run("用户/项目/运行ID").metrics(["train/loss"], all=True)` 获取完整历史。

手机只读取服务器本地的曲线、实验前报告、文本和视频。未提供本地文件的纯云端运行不会自动出现。

## Claude Link 实验产物规范（claude-link/v1）

新增或修改训练、评估、推理代码时，使用 SwanLab 记录，同时在每个 run 根目录输出以下手机端可读的文件。SwanLab 用于跟踪，离线副本用于复核。不得把 SwanLab 登录密钥、环境变量、隐私样本或模型权重写入展示文件。

- 每次运行独立目录。沿用项目当前的作业调度和归档规则。不要覆盖旧运行。不同任务、种子、重跑分开，显式续训沿用 run_id 和步数。不要为整理旧数据重启训练。
- 使用 UTF-8。全程只由 rank 0 或一个协调进程写。JSONL 每行一个完整对象并换行、及时 flush。JSON 和视频先写同目录临时文件，完成后原子替换。只记录确实测到的数值，禁止 NaN、Infinity。缺失字段省略，不补零。
- step 统一为非负整数，表示已完成的优化器更新次数或 PPO 迭代次数，基线用 0。环境步数、样本数、token 数分别作为指标。SwanLab 采用同一个显式 step，异步评估按对应权重的 step 对齐，不用到达次序、视频编号或 日志行号。相同指标、相同 step 的最后一个有效值生效。
- run.json 是清单，至少含 schema、project、run_id、task、seed、videos。另存 config.json 记录真实模型、数据版本、参数、代码版本、指标单位及定义。在线 run 建立后写入真实的 swanlab_url 和 swanlab_run_id。未上线时省略链接。可记录 status 和开始、完成时间，训练完成不代表已持久化。
- metrics.jsonl 逐步追加标量，使用和 SwanLab 完全一致的指标名和值。采用 train/、loss/、eval/、progress/、memory/ 等前缀。训练与稀疏评估可以分行，优先记录 train/loss、train/mean_reward、eval/correct 等实际存在的量。初始化、渲染进度和调试日志另放 progress.jsonl。不要把问题、视频或多维张量混入标量。
- 文本任务用 rollouts.jsonl，每条包括 step、sample_id、prompt、response。可选 kind、reference、evidence、correct、tokens、reward。跨步比较固定相同的 sample_id 和输入，重复采样用不同 ID。保留原始可见输出、工具返回和评分，拒绝用参考答案补齐失败回答。只放获准展示的固定样本。完整逐题评测另存。
- 视频任务用 videos/step-00000200/episode-000.mp4 等相对路径。采用独立可播放 MP4、H.264、yuv420p，推荐 faststart，按真实帧率编码并记录 fps、duration_s、episode_id。视频成功关闭并验证能解码后，才向 run.json 的 videos 数组加入 step、file、title、metrics。file 必须位于本 run 内，不得写绝对路径或使用 ..。同一步的多个 episode 各有唯一文件名，聚合评估写回 metrics.jsonl 的 eval/*。保留失败回放，参考动作和真实策略分开标明。
- 验收时核对 SwanLab 和本地的同一步指标、固定样本及视频，检查相对路径、关键帧解码及实际步数。资源不足时缩减展示样本，保留完整原始记录。不要仅凭 SwanLab 上传、训练退出或能在手机预览就声明已归档。

### 最小格式示例

以下字段与数值仅用于说明格式。文本任务或视频任务只需写适用的产物。

`run.json`

```json
{"schema":"claude-link/v1","project":"demo","run_id":"walk-s7-a","task":"walk","seed":7,"videos":[{"step":200,"episode_id":"000","file":"videos/step-00000200/episode-000.mp4","title":"直行测试","fps":25,"duration_s":12.4,"metrics":{"completion_fraction":0.92,"fell":false}}]}
```

`metrics.jsonl`

```jsonl
{"step":0,"eval/completion_fraction":0.12}
{"step":200,"train/mean_reward":0.75,"loss/value":0.18,"train/steps":409600}
{"step":200,"eval/completion_fraction":0.92}
```

文本任务的 `rollouts.jsonl`

```jsonl
{"step":0,"sample_id":"q7","prompt":"2+3 等于多少？","response":"4","reference":"5","correct":false}
{"step":200,"sample_id":"q7","prompt":"2+3 等于多少？","response":"5","reference":"5","correct":true}
```

## 兼容历史实验

- 语言模型的 `metrics.jsonl` 以 step 为横轴。缺少 rollouts.jsonl 时读取 `examples.jsonl`，将 question 映射为 prompt。旧版有文本的 baseline.json、final.json 分别放在 step 0 和最后记录步。既无输入又无输出时忽略该条，只有得分的记录不会显示成回答。
- 机器人训练优先读取 metrics.jsonl。旧版只有 progress.jsonl 时只读 stage 等于 PPO 的行，用 completed 作为迭代步，保留训练奖励、跌倒次数、吞吐与损失等。旧版视频清单使用 videos 的 iteration 和 file，包含最终策略和中间回放。读取各视频旁的 metrics.json。相同步数有多个视频时不自动推断聚合值。
- 查看本地结果不需要 SwanLab 密钥。链接只接受 https://swanlab.cn 下的运行链接，优先读取清单，其次读取 swanlab-run.json 中的链接。

## 预览范围

按项目布局最多检查 256 个项目目录。每个根目录检查前 512 个非隐藏子目录，实验页最多列出最近的 256 次运行。行式日志读取末尾 8 MiB，每项指标按极值和端点保留最多 720 点。每个实验最多 128 个指标、60 万个数值、100 段视频及 512 条样本记录。文本样本预览合计约 1.6 MB，单字段过长会截断。按需打开文件查看原始记录。
