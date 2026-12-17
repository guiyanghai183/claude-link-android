## 桌面对话与 VPN 连接

手机可以通过局域网或能访问电脑的 VPN 查看桌面记录，不需要先连接 SSH 服务器。

1. 在 Android 上安装本页的 ClaudeLink-v0.4.1.apk，或使用正式版内的更新功能。
2. 在 Windows 上运行本页的 ClaudeLink-Desktop.exe，选择手机能访问的电脑 IPv4 地址，点击“开启配对”。默认 TCP 端口为 18766，可以修改。
3. 在手机上打开“服务器 → 桌面对话 → 扫码连接电脑”。如果使用分应用 VPN，请确保 Claude Link 在允许列表内。

本机 Codex 对话可查看已有的用户和助手文字。ChatGPT 默认显示标题和原对话链接，若要在 Claude Link 内阅读正文，请在电脑端载入匹配账号的 ChatGPT 官方导出文件。桌面工具依赖本机缓存，部分记录可能只有标题。

配对码仅可使用一次，5 分钟内有效。关闭电脑端窗口即停止共享。请勿将配对码发给他人或将服务暴露到公网。

Windows 工具未做代码签名。两份安装文件的 SHA-256 校验值见 SHA256SUMS.txt。

[使用说明及 VPN 排查](https://github.com/guiyanghai183/claude-link-android/blob/v0.4.1/desktop/README.md)
