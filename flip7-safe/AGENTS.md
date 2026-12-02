# Flip7 Safe 云端项目交接

当前开发版本为 **1.4.1**，基于手机导出的 **1.4.0**。云端维护请从 [项目说明](README.md) 和 [1.4.1 改动](feature-1.4.1/) 开始。正式签名材料由发布者在本机管理。

下文是 1.1.1 固定版的历史交接，保留用于旧版追溯和明确要求回滚时参考。涉及手机的命令只可在连接目标设备的本地环境按用户当次授权运行。

## 1.1.1 历史归档

**维护决定（2026-11-26）：固定在 Flip7 Safe 1.1.1。** 新对话以本文件和本目录的归档为准。用户下次若只说“安装当前版”或“装回固定版”，默认指下表第一行。重新开发、升级、清除数据、实机切屏测试都需要与当次请求相符的授权。以前的“同意”、历史文档中的测试步骤以及下面的命令示例均不是新操作的授权。

## 1. 当前应该用哪个包

| 用途 | 文件 | Android 版本名 | 内部版本码 |
|---|---|---|---|
| 最后成功装在本机的版本，覆盖重装首选 | [1.1.1 回滚安装包](outputs/v1.1.1/Screens-Flip7-Safe-1.1.1-rollback.apk) | 1.1.1-flip7safe | 5 |
| 原始发布基准，供校验和追溯 | [1.1.1 原始安装包](outputs/v1.1.1/Screens-Flip7-Safe-1.1.1.apk) | 1.1.1-flip7safe | 4 |

两者的包名都是 `io.github.rakinrkz.flipctl.flip7safe`。手机先前装过 1.2.0（码 5），直接覆盖码 4 的旧包时，系统返回 `INSTALL_FAILED_VERSION_DOWNGRADE`。随后以原始 1.1.1 为基础，仅将二进制清单中的版本码从 4 调到 5，并用同一把原签名密钥签署。保留数据覆盖安装返回 `Success`，安装后未启动应用或切换屏幕。**单看版本码 5 分不清 1.2.0 和 1.1.1 回滚包**，应核对版本名或整包 SHA-256。

本次整理时 ADB 未找到目标手机。因此最后一次成功安装有记录，当下设备内容没有重新读回。此次固定的是项目的交付基线和后续安装选择，没有变更手机应用商店、系统更新策略或其他应用。官方 Screens 使用独立包名 `io.github.rakinrkz.flipctl`。

| 标识 | SHA-256 |
|---|---|
| 固定回滚 APK | `4a2afbbc9443121a0f63137c348e9397272d04045d3a5c91b77414657ee7d0db` |
| 原始 APK | `5c8caae951b71b9e739789a21fadd0b4423681c0784d85fee2f7e40e311eb89f` |
| 两包的签名证书 | `ccee5b7991ec9dc64b510ef7f69cf7b84a363ab25a41fa9b52e7f87951519bcc` |
| 两包的 classes.dex | `242d3dbf614dc10bc452e01785a6384120f3db8cafcb2854a0815621c07b80bd` |
| 两包的屏幕控制脚本 | `55ee1d06dd0598ac2306dfa30f0c48cdf2fd482b3ad19d08cb04ac959328a3c1` |

## 2. 设备和实机结论

目标是用户的三星 Galaxy Z Flip7，型号 `SM-F7660`。记录的固件为 `F7660ZSSDCZJ1`，用户提供的安全补丁日期为 2026-10-05、内核为 `6.6.127-android15-8-abogkiF7660ZSZJ1-4K`。定制项目来自上游 `RakinRkz/flip-ctl`，源自提交 `8e7f883db1ebf8aaa2f60ce89f6e59fde9bc4a5f`。日常操作依赖已运行并获用户授权的 Shizuku；历史短测使用 ADB shell 权限，全程无需 Root。

- **已实测双屏可以同时点亮。** 当时固件枚举了 0 CLOSED、1 TENT、2 HALF_OPENED、3 OPENED、4 CONCURRENT_INNER_DEFAULT。在有独立恢复看护的约 15 秒测试中，请求状态 4 后，系统两次记录内外屏均为 ON；用户目视确认“内外屏都亮了，内屏正常”。结束后回到 3 OPENED，内屏 ON、外屏 OFF，并完成临时文件清理。[短测证据摘录](evidence/device-test.json)
- **摄像头安全区有本机数据。** 外屏逻辑 ID 为 1，自然尺寸为 948 × 1048 px，密度 380 dpi。系统给出的摄像头包围矩形为 `(428,839)–(948,1048)`；短测外屏视口旋转 180°，对应矩形变为左上方的 `(0,0)–(520,209)`。它是避让用矩形，不能当成两个镜头孔的精确轮廓。运行时优先使用系统切口和 Insets。[安全区域实现](maintenance/source/app/src/io/github/rakinrkz/flipctl/CoverSafeArea.java)
- **仍待实机验收。** 上述短测验证了显示状态和可见光亮。没有验证长期锁屏恢复、第三方应用独立显示与触控、四方向全部握姿、三星实际字体下的开关布局，也没有测量本版本的待机电流或内存 PSS。用户曾反馈自动旋转不准确；回到 1.1.1 是版本选择，不代表该问题已解决。

## 3. 1.1.1 的功能和已知行为

| 功能 | 固定版本的行为 |
|---|---|
| 主屏、外屏、双屏 | “主屏”撤销人为覆盖，恢复铰链的正常策略。“双屏”默认只发起一次请求，区别于历史 15 秒限时短测。“仅外屏”需要可用的浮动返回入口。 |
| 自动旋转 | 设置中有自动、跟随系统和四种固定方向，保留角度偏移、横屏反转和竖屏上下反转。默认开启竖屏上下反转，只对调两个竖屏目标。1.1.1 使用自己的传感器逻辑；用户先前在 1.2.0 试用过的“切换时继承展开内屏方向”不属于这个版本。 |
| 界面与语言 | 有简体中文、英语、主题、外屏时钟、浮动按钮、隐藏本应用状态栏、帮助、通知和快捷设置磁贴。深色背景为纯黑。主页面及设置页有滚动布局；1.2.0 的单页网格不适用。三星工具页已经移除。 |
| 后台 | “解锁后恢复双屏”默认关闭。显式开启后，在下一次选择双屏时启动维持循环；1.1.1 的正常检查间隔为 5 秒。此前 1.2.0 的 30 秒退避和相应节能数字不能用于本版。 |
| 系统边界 | 避孔、时钟和应用内旋转适用于 Safe 自身界面，三星系统时钟及第三方界面由各自进程控制。主动选择外屏／双屏时，程序可能通过已授权的 Shizuku 为自身申请悬浮窗权限。 |

上述“默认”指干净安装的代码默认值。回滚安装保留了用户数据，不能据此断言手机当前每个开关的取值。[偏好定义](maintenance/source/app/src/io/github/rakinrkz/flipctl/AppSettings.java) · [旋转控制器](maintenance/source/app/src/io/github/rakinrkz/flipctl/CoverRotationController.java) · [屏幕控制脚本](maintenance/source/flipctl.sh)

## 4. 新对话如何接手

1. **先确认任务是查看、诊断、安装还是测试。** 仅查项目状态时，在 Mac 项目根目录运行下面的离线校验即可。无需连接手机，也无需签名密钥。
2. **只读诊断。** 用户要求查看设备时，可用保留的[只读诊断工具](outputs/Flip7-只读诊断.command)，或用原生 ADB 查询。上游电脑端 `flip-ctl status` 和 `doctor` 会先推送脚本，不能用于严格只读的诊断。不要为检查版本而打开应用。
3. **只安装。** 用户明确要求安装时，先确认是授权的目标手机、当前处于正常展开状态、没有活动的强制显示控制。若正由 Safe 或官方 Screens 控制，先让用户从相应控制器返回“主屏”。使用下列覆盖安装命令，成功后停止。签名冲突或版本码更高时，保留用户数据并报告具体错误。
4. **切屏与恢复。** 只有用户明确要求实机切换时才进行。通常通过当前控制器的“主屏”返回。官方版与定制版共用全局显示状态，如有维持循环，应先退出正在控制的那一版；单独重置状态可能被再次覆盖。界面无响应时，侧键与音量减键同时按住约 7 秒可强制重启。历史操作记录不构成再次切屏、重启或授予权限的许可。

从本项目根目录核对文件：

```sh
(cd outputs/v1.1.1 && shasum -a 256 -c SHA256SUMS)
```

用户另行要求查看设备时，以下命令只读：

```sh
adb devices -l
adb -s "${ANDROID_SERIAL:?请先选择目标手机}" shell getprop ro.product.model
adb -s "${ANDROID_SERIAL:?请先选择目标手机}" shell dumpsys package io.github.rakinrkz.flipctl.flip7safe | grep -E 'version(Name|Code)='
adb -s "${ANDROID_SERIAL:?请先选择目标手机}" shell cmd device_state state
```

用户明确要求重装当前版时使用：

```sh
adb -s "${ANDROID_SERIAL:?请先选择目标手机}" install -r --no-streaming outputs/v1.1.1/Screens-Flip7-Safe-1.1.1-rollback.apk
```

## 5. 源码、验证与清理

[maintenance/source](maintenance/source) 是本次从旧基线及历史修改记录恢复的 **1.1.1 维护源码**。为防止误留 1.2.0，本次使用现有 Android SDK 35、Build Tools 35.0.0、JDK 25 和保留的四个 Shizuku JAR 实际重新编译，然后按各自版本码与两个签名包比对。两个包分别通过全部 **11 个非签名条目**的逐字节核对，包含 DEX、二进制清单、资源、脚本和许可证。校验程序在临时目录构建，不改动归档 APK，不联网，不访问设备或签名密钥。[复核脚本](maintenance/verify_source.py)

在这台 Mac 的项目根目录可复现：

```sh
python3 maintenance/verify_source.py
JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home python3 maintenance/run-java-tests.py --source maintenance/source
python3 maintenance/tests/Flip7-Safe-shell-tests.py --source maintenance/source/flipctl.sh
python3 maintenance/tests/Flip7-Safe-state-tests.py --source maintenance/source/flipctl.sh --java maintenance/source/app/src/io/github/rakinrkz/flipctl/FlipShell.java
```

本轮离线回归结果为 6,147 项 Java 断言、22 项 Shell 隔离测试、23 项状态解析及脚本缓存测试全部通过。Java 测试使用几何模型和模拟 Android 接口，Shell 测试使用模拟命令。JDK 弃用提示及依赖注解警告没有阻止编译。另机复核时，`ANDROID_HOME` 可指定 Android SDK，`FLIP7_JDK` 可指定复核脚本所用 JDK。

签名材料只保留在本机 `maintenance/private-signing/`，已设私有目录权限并加入项目忽略规则。现有包直接安装即可。不要在聊天、截图、源码包、版本库或远程服务中披露密钥或口令。[开源许可](maintenance/source/LICENSE) · [第三方许可](maintenance/source/THIRD_PARTY_NOTICES.md)
