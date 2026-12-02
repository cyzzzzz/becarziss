# Flip7 Safe · Galaxy Z Flip7

当前开发版为 **1.4.1-flip7safe**，Android 版本码 6。项目面向三星 Galaxy Z Flip7（SM-F7660）。1.4.1 以设备导出的 1.4.0 安装包为输入，在原有界面入口接入外屏系统旋转和最长 5 分钟的外屏熄灭时间，并区分旋转与刷新图标。

| 文件 | 用途 |
|---|---|
| [1.4.1 正式签名 APK](outputs/v1.4.1/Screens-Flip7-Safe-1.4.1.apk) | 可覆盖同签名 1.4.0，SHA-256 为 `203c85250d7dfaaf1544ea63a553efc0a6945f0036702e4d375a854aea85fe02` |
| [1.4.0 构建基线](outputs/device-export-2026-12-01/Flip7-Safe-f54d1efaf4bc.apk) | 原始 APK，构建时强制检查 SHA-256 |
| [1.4.1 补丁与测试](feature-1.4.1/) | Java、Shell、图标资源、DEX 入口补丁和打包工具 |
| [1.1.1 维护源码](maintenance/source/) · [旧版归档](outputs/v1.1.1/) | 保留旧版复核和回滚所需资料 |
| [交接记录](AGENTS.md) · [实机证据摘录](evidence/device-test.json) | 设备兼容性和历史验证范围 |

## 在云环境中运行

从仓库根目录进入 `flip7-safe/`。以下检查只需 Python 3、POSIX Shell 和常用 Linux 命令。

```sh
cd flip7-safe
python3 feature-1.4.1/tests/rotation-test.py
python3 feature-1.4.1/tests/timeout-test.py
(cd outputs/v1.1.1 && sha256sum -c SHA256SUMS)
sha256sum -c SHA256SUMS
```

完整构建使用 Android SDK Platform 35、Build Tools 35.0.0、JDK、Git 和 Apktool 3.0.3 的官方 JAR。已验证的 JDK 版本为 25。设置 `JAVA_HOME`、`ANDROID_HOME`，并将 `APKTOOL_JAR` 指向该 JAR 的路径。构建脚本会核对 JAR 的 SHA-256。工具来源见 [Apktool 3.0.3](https://github.com/iBotPeaches/Apktool/releases/tag/v3.0.3)。

```sh
python3 feature-1.4.1/build.py --apktool "$APKTOOL_JAR" --unsigned
python3 feature-1.4.1/tests/check_dex_links.py --apktool "$APKTOOL_JAR" --java "$JAVA_HOME/bin/java" --apk outputs/v1.4.1/Screens-Flip7-Safe-1.4.1-unsigned.apk
```

无签名产物用于云端构建复核。可安装的正式 APK 由发布者在本机签名。三星外屏桌面实际旋转、旋转后触控坐标及空闲 5 分钟熄屏仍需在手机上验收。

[上游 MIT 许可](maintenance/source/LICENSE) · [第三方许可](maintenance/source/THIRD_PARTY_NOTICES.md)
