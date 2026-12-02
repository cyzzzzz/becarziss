# Flip7 Safe 维护交接

云端开发从 [1.4.1 补丁与测试](feature-1.4.1/) 开始。构建输入是 [1.4.0 基线 APK](outputs/v1.4.0/Screens-Flip7-Safe-1.4.0.apk)。构建和校验命令见 [README](README.md)，发布包校验值见 [SHA256SUMS](SHA256SUMS)。

## 版本与维护

| 版本 | 用途 |
|---|---|
| 1.4.1（版本码 6） | 当前开发版本。使用 Shizuku 控制物理外屏方向，可设置 5 秒到 5 分钟的外屏熄灭时间。 |
| 1.4.0（版本码 5） | 重建 1.4.1 所需的原始应用。 |
| 1.1.1（版本码 4、5） | [旧版归档](outputs/v1.1.1/)。回滚包使用版本码 5。安装前核对版本名、签名及目标设备上的版本码。 |

[maintenance/source](maintenance/source/) 对应 1.1.1。该归档的源码复核工具为 [verify_source.py](maintenance/verify_source.py)。Android 签名密钥与口令仅由发布者在本机管理。云端使用无签名构建命令。

## 设备验证

Galaxy Z Flip7（SM-F7660）曾在短时测试中同时点亮内外屏。撤销覆盖后恢复了正常铰链策略。外屏安全区和状态变化见 [匿名化技术结果](evidence/device-test.json)。1.4.1 的桌面实际方向、触控坐标以及五分钟熄屏仍需实机验证。

实机诊断、安装和切屏按当次授权分别执行。诊断优先只读。使用当前控制器的「主屏」退出显示覆盖，再切换控制器或更新 APK。诊断工具产生的原始输出留在本机；对外发布前审核内容、元数据和附件。

[上游项目](https://github.com/RakinRkz/flip-ctl) · [许可](maintenance/source/LICENSE) · [第三方许可](maintenance/source/THIRD_PARTY_NOTICES.md)
