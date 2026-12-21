# Claude Link 0.4.11

## 划词翻译

在“服务器 → 划词翻译”填写阿里云百炼北京地域的 API Key，保存后即可使用。应用不预置密钥。密钥由 Android Keystore 支持的设备凭据库加密保存，可在同一处替换或移除。

- 在“结果 → 文本样本”长按选词后点“翻译”，或点题目右侧的“译”翻译整题。参考答案、模型回答、工具输出和纯文本文件也支持划词。桌面对话的助手消息先点“选译”。
- 译文在底部面板中显示，可复制、展开原文或关闭。题目和译文使用随包附带的 [KaTeX](https://github.com/KaTeX/KaTeX) 0.19.1 离线排版，支持行内、独立公式和常用数学表达式。不支持的公式保留原文。公式资源及许可证见 [math](android/app/src/main/assets/math/LICENSE)。
- 只有主动点击翻译才会向千问发送选中片段或所选整题。使用 qwen3.7-flash，调用占用个人 API 额度。请勿翻译不允许发送给云端服务的材料。若选区涉及公式，按完整公式处理。

## 手机曲线与实验浏览

曲线支持手机全屏查看。单指横向拖动读取采样值，双指缩放或平移，前后箭头可精确到相邻采样点。“全程”恢复完整范围。坐标刻度和指标卡片随可用宽度与系统字号调整。

[实验视图与统一记录格式](docs/EXPERIMENTS.md) 支持按项目、任务和种子查找运行，从曲线跳转到评估视频或文本样本，在手机上对照同一道题不同训练步的回答。

手机端桌面对话支持 Markdown。Codex 流式回复与历史回复共用排版，代码块可横向滚动和复制，表格可左右滑动。只渲染消息中的文字，不自动加载远程图片。

正式版的应用更新交由 Android 系统下载。点击“后台下载”可关闭进度窗口。重新打开应用后可查看进度，校验通过后点“继续安装”。系统节电策略或网络限制可能让下载暂时排队。升级到 0.4.4 的这一次仍使用旧下载器，可通过浏览器直接下载安装。

[桌面对话](desktop/README.md) 支持长期配对。更新 Android 和 Windows 工具后扫码一次，以后通过局域网或 VPN 重新连接，无需重复扫码。新版 Windows 界面将配对状态、连接地址和共享权限放在同一窗口。默认只读，打开“允许手机续聊”即可在 Claude Link 里继续本机 Codex 原会话。也可以浏览 ChatGPT 标题、打开原对话，或载入 ChatGPT 导出的文件查看正文。

Android 客户端通过 SSH 连接 Linux 服务器。底栏提供 Codex、算力、曲线、结果和服务器五个入口，浅色与深色外观跟随系统。

## 首次连接

[GitHub Releases](https://github.com/guiyanghai183/claude-link-android/releases/latest) 提供正式版 APK 和 Windows 配套工具。已安装正式版的用户可以在应用内检查更新。桌面对话也可在未连接 SSH 时从“服务器”页打开。

本地测试包名为 `com.mobileclaude.app.lab`，桌面名称为 Claude Link Lab。可以与原版并存。由于应用存储隔离，需要重新添加服务器。填写同一个 SSH 用户和服务器，即可访问该用户原有的 Codex 历史和实验文件。手机上的旧草稿不会自动迁入。

首次登录后用手机密钥连接。应用比对并同步内置的 Python 服务，服务仅监听服务器回环地址，通过 SSH 隧道访问。新版与旧版共用同一用户的桥接服务，交替连接可能切换服务版本。如果曲线接口失效，请用新版断开并重新连接。

## 日常操作

- **Codex**　点右上角加号新建对话，点“历史”搜索最近 200 个会话的标题、摘要、项目路径或 UUID。点窗口名可切换已打开的对话。每台服务器最多保留 6 个 Codex 窗口，旧的 Qoder 窗口不占用名额。
- **历史续聊**　已打开的会话复用原窗口，已结束的会话通过 Codex 恢复。运行中的普通 SSH 终端转入持久窗口后，原 SSH 连接将停止收发该终端内容。详见[正在使用的终端](docs/RUNNING_TERMINALS.md)。
- **算力**　查看 GPUQ 任务和 NVIDIA 显卡页面，每两秒刷新。页面只读，支持查看分配情况、显存、利用率、温度和进程。
- **曲线**　选择实验后切换训练、评估和资源指标卡。滑动读数，点“查看最近的评估结果”跳转到对应步。右上角“文件”可直接打开指标日志或缩放图片。
- **结果**　切换评估步查看视频、评分与文本样本。点“文件”可按视频、曲线或图片筛选并浏览其他目录。实际视频解码能力取决于手机。

## 文件浏览中的曲线格式与边界

- 支持带表头的 CSV、TSV，JSON 对象数组、列数组、Trainer 的 log_history、TensorBoard 导出的三元组，JSONL、NDJSON，以及每行含 `step=10 loss=0.21` 等数值的 LOG。
- 优先使用 global_step、step、迭代数或 epoch 等数值横轴，缺失时使用记录序号。按写入顺序展示。忽略非有限值，单个指标超过 720 点时按区间保留极值和首尾。首尾、最高、最低取自本次读取范围。
- 超过 8 MiB 的行式日志读取末尾片段。完整 JSON 限 8 MiB。最多解析 48 个数值列、60 万个数值。大文件可以单独导出需要的指标。原文预览上限为 300,000 字节。
- 直接打开不超过 64 MiB 的 tfevents 文件需要桥接服务使用的 Python 环境可导入 `tensorboard`。其他格式使用标准库。

## Codex / ChatGPT 对话接力

1. 在 Codex 或 ChatGPT 对话中说“生成该对话的二维码供我在 Claude Link 中使用”。`Claude Link 对话接力` 插件会把当前目标、已完成证据、约束和下一步压缩进二维码，不上传到临时中转服务器。
2. 在 Claude Link 的“Codex”页点击右上角 `⋮`，选择“扫码接力”，扫描二维码并核对预览。如需退出，可点击左上角“返回”或使用系统返回键/手势。点击“继续回答”后才会创建新的 Codex 窗口。
3. 若二维码含真实 Codex 会话 UUID，Claude Link 会先检查当前 SSH 服务器的 `~/.codex/sessions`；存在时恢复原会话，不存在时使用接力摘要启动新会话。ChatGPT 对话和跨主机接力始终采用摘要启动。

二维码是自包含数据，任何能扫描它的人都能读取其中的接力摘要。生成端会拦截常见密钥格式，但仍不应把密码、Cookie、API Key、访问令牌或无关个人信息放入摘要。

## 本地构建

使用 JDK 17、Android SDK 36 和 Build Tools 35.0.0。在仓库根目录执行以下 PowerShell 命令。

```powershell
python -m unittest discover -s server/tests -v
Set-Location android
./gradlew.bat :app:testDebugUnitTest :app:assembleDebug -PlocalApk
```

本地构建使用开发签名，关闭应用调试和正式版自动更新。正式版保留原包名和发布流程。内置服务脚本位于 `android/app/src/main/res/raw/mobile_claude_server.py`，必须与 `server/mobile_claude_server.py` 一致。

## GitHub 自动发布

推送形如 `v0.3.4` 的版本标签后，GitHub Actions 会测试项目、使用仓库 Secrets 签名 release APK，并创建包含 APK、SHA-256 和 `latest.json` 的 GitHub Release。首次配置与发布步骤见 [`docs/GITHUB_RELEASES.md`](docs/GITHUB_RELEASES.md)。
