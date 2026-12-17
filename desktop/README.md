# Claude Link 桌面对话

## 在手机查看电脑上的对话

1. 在 Windows 上打开已登录的 ChatGPT 或 Codex 桌面客户端。先让桌面客户端加载会话列表。电脑与 Android 手机可以在同一可信局域网，也可以由手机通过 VPN 访问电脑。
2. 运行 `ClaudeLink-Desktop.exe`，选择手机可访问的电脑 IPv4 地址、端口和要分享的来源。勾选 Codex 会共享可读取的消息正文。勾选 ChatGPT 默认共享标题、更新时间和会话编号。
3. 如果希望在 Claude Link 内读取 ChatGPT 正文，可先点“载入 ChatGPT 导出文件”，选择[账号导出的 ZIP 或 conversations JSON](https://help.openai.com/en/articles/7260999-exporting-your-chatgpt-history-and-data)。工具仅保留与本机当前 ChatGPT 目录匹配的可见文字，读取当前分支。ZIP 中匹配的 JSON 解压后合计不得超过 256 MiB。分卷可单独选择。导入内容是导出时的快照。
4. 点“开启配对”。如 Windows 显示防火墙提示，仅在可信专用网络允许该应用。无需配置端口映射。
5. 在 Claude Link 0.4.1 中点“服务器 → 桌面对话 → 扫码连接电脑”。已经连接 SSH 时也可以点“Codex → 历史 → 桌面对话”。用手机扫自己电脑屏幕上的配对码，核对地址并连接。
6. 按 ChatGPT 或 Codex 筛选，搜索标题，点刷新读取当前索引。带 ↗ 的条目通过系统打开 ChatGPT 官方网址，请在手机上使用同一账号和工作区。已导入正文的 ChatGPT 会话可从详情页回到原对话。Codex 本地消息仅供查看，不会向电脑发送命令。
7. 在电脑点“停止共享”或关闭窗口，即可拒绝后续请求。手机点“断开电脑”会移除本机保存的连接凭据。重启共享需重新扫码。

## 通过 VPN 访问

- Windows 工具默认监听所选地址的 TCP 18766，可在开启配对前改成 1024 到 65535 之间的可用端口。工具不会修改防火墙规则或建立公网映射。更改地址、端口或重启共享后请重新扫码。
- 选择电脑在目标内网中的地址。如果使用组网 VPN，也可选择电脑在该 VPN 上的地址。支持 IPv4 的 10.0.0.0/8、172.16.0.0/12、192.168.0.0/16 和 100.64.0.0/10。请勿选择手机的 VPN 地址或与电脑无关的服务器地址。
- 手机先连 VPN，再扫码。分应用 VPN 需包含正式版 Claude Link（`com.mobileclaude.app`）。确认 VPN 路由覆盖目标电脑，且 VPN 策略和电脑防火墙允许从手机所在的 VPN 网段访问所选 TCP 端口。仅能访问指定网站或 SSH 服务器的 VPN 可能无法访问桌面工具。
- 如果出现超时，请对照配对窗口检查 IP 和端口。连接失效时，先检查电脑是否休眠或停止共享，再重新扫码。不要把该端口开放到公网。

## 使用范围

- 当前版本适配 Windows 用户目录下的 `.codex/sqlite/codex.db`、`state_5.sqlite`、`thread_history_1.sqlite` 和本地会话文件。这些是客户端内部的缓存格式，更新后可能变化。不会读取登录令牌。不同来源独立核对账号范围，检测到同一来源有多组账号或账号变化时暂停读取该来源。旧版无账号标识的 Codex 记录、子代理、已归档或已从本机目录移除的记录不在列表内。
- 每个来源最多显示最近 2000 条。部分对话可能只有索引。Codex 优先读取本地消息表，再尝试 JSONL 和 Zstandard 日志。单条消息最多显示 4 万字符。只读取可见的用户和助手文本，不传输工具日志、附件或内部推理。
- 电脑只在手动开启配对后监听所选内网或 VPN 地址，使用临时 TLS 证书并通过扫码固定其指纹。配对码 5 分钟内仅可使用一次，连接最长 8 小时。任何拿到未用配对码的人都有机会抢先连接，请勿转发或公开展示。手机通过 Android Keystore 加密保存连接凭据。电脑和手机直接通信，不需要 SSH 服务器中转。
- 本地测试包沿用 Claude Link Lab 的独立包名，与 GitHub 上的 Claude Link 正式版并存。Windows 工具未做代码签名。

## 开发测试

在项目根目录使用 Python 3.12 安装 `desktop/requirements.txt` 中的依赖。运行 `python -m unittest discover -s desktop -v`。使用 `python desktop/desktop_link.py` 启动。若需打包，在 Windows 上安装 PyInstaller 后运行 `python -m PyInstaller --onefile --windowed --name ClaudeLink-Desktop desktop/desktop_link.py`。可用 `ClaudeLink-Desktop.exe --self-test` 验证界面依赖、临时证书和二维码生成。
