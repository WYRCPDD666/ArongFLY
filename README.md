# 阿瑢FLY

阿瑢FLY 是基于 [AlikDrone Hub](https://github.com/Dazdra/AlikDrone-Hub)（GPLv3）的 Android 修改版，运行在 DJI 遥控器（Android）上。

本版本保留原项目的应用管理、Taskbar、遥控器信息和安装功能，并针对 **DJI RC Plus 2 / TKPL2** 增加了屏幕虚拟按键与摇杆映射。

原项目版权归原作者及贡献者所有。原项目说明见 [README_UPSTREAM.md](README_UPSTREAM.md)，许可证见 [LICENSE](LICENSE)。

## 阿瑢FLY 主要改动

- 应用名称、主界面标题和 Taskbar 品牌改为 **阿瑢FLY**。
- 新增控制器屏幕映射：
  - 左右摇杆、L1–L3、R1–R3、C1–C3、红键和快门。
  - 在“编辑”模式下拖动虚拟控件位置，位置会自动保存。
  - 每个按钮可单独调整大小；可调整摇杆的显示范围、X/Y 灵敏度以及按键触发延迟。
- 摇杆信号方式可按左/右摇杆分别选择：
  - **回中不输出**：向外推杆时输出；往回拉时立即停止；回到中心后可再次触发。
  - **持续输出信号**：回中时在虚拟摇杆中心保持触点。左右摇杆都选择此模式时，两个摇杆的触点从一开始就同时存在，可避免双摇杆启动时中断另一侧；按键同时加入时仍可能出现一次极短的手势重建。
- 左上角增加“编辑”“映射：开/关”和“关闭”悬浮按钮：
  - “映射：开/关”切换映射状态。
  - “关闭”会同时停止映射并隐藏所有悬浮窗。
  - 控制器映射页提供“显示悬浮开关”复选框，可随时重新显示或隐藏该悬浮开关。
- 捐赠信息改为当前版本的维护者收款信息。

## 下载

- [最新 Release](https://github.com/WYRCPDD666/ArongFLY/releases/latest)
- 当前版本 APK 资产名：`ArongFLY-1.5.19.apk`

> **安装提示：** 当前发布 APK 未使用原 AlikDrone Hub 的正式签名密钥。如果设备上已经安装了签名不同的版本，更新安装可能失败，需要先卸载旧版本再安装（卸载会清除原有设置和按键布局）。

## 安装与使用映射

1. 安装 `ArongFLY-1.5.19.apk`。
2. 打开阿瑢FLY，进入 **控制器映射**。
3. 点“打开无障碍设置”，启用 **TKPL2 屏幕映射**。
4. 回到控制器映射页，点“启用映射”。
5. 打开需要控制的 App；点左上角“编辑”拖动虚拟控件到目标位置，完成后点“完成”。
6. 正常控制时会按下层 App 对应位置注入触摸；点“映射：开/关”可临时开关，点“关闭”会关闭映射并隐藏全部悬浮窗。

映射在编辑状态下由悬浮层接收触摸；正常映射时悬浮层只显示、不拦截触摸。需要重新显示被关闭的悬浮开关时，回到控制器映射页勾选“显示悬浮开关”。

## 构建

需要 JDK 17 和 Android SDK 30：

```bash
./gradlew assembleGithub
```

生成的 APK 位于 `app/build/outputs/apk/github/app-github.apk`。

如需正式签名，在项目根目录放置 `keystore.properties`（字段见 `keystore.properties.example`）。没有该文件时，`github` 构建会回退到调试签名。

## 许可与上游

- 本项目采用 **GNU General Public License v3.0**，见 [LICENSE](LICENSE)。
- 基于 [Dazdra/AlikDrone-Hub](https://github.com/Dazdra/AlikDrone-Hub) v1.5.19-beta 修改。
- 上游项目说明：[README_UPSTREAM.md](README_UPSTREAM.md)
- 原项目官网：[alik-drone.ru/hub](https://alik-drone.ru/hub/)
