<div align="center">

# 纸飞工作台 · PaperFly Stage

<p><strong>简体中文</strong> &nbsp;·&nbsp; <a href="README_EN.md">English</a></p>

**为 Android 平板与手机打造的实时多应用工作台**

把正在用的应用留在侧栏或顶部卡片栏，随时一眼看清实时画面；轻点即切主窗口，拖入主区即成分屏，常用组合一键唤醒。

<p>
  <a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">
    <img src="https://img.shields.io/github/v/release/businiaoyo/paperfly-stage?style=flat-square&label=%E6%9C%80%E6%96%B0%E7%89%88%E6%9C%AC&color=1b2029" alt="最新版本" />
  </a>
  <img src="https://img.shields.io/badge/Android-11%2B-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 11+" />
  <img src="https://img.shields.io/badge/%E6%97%A0%E9%9C%80_Root-%E6%97%A0%E7%BA%BF_ADB_%2F_Shizuku-4b5563?style=flat-square" alt="无需 Root" />
  <a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">
    <img src="https://img.shields.io/github/downloads/businiaoyo/paperfly-stage/total?style=flat-square&label=%E7%B4%AF%E8%AE%A1%E4%B8%8B%E8%BD%BD&color=2563eb" alt="累计下载" />
  </a>
</p>

<p>
  <strong><a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">下载最新 Android 安装包</a></strong>
  &nbsp;·&nbsp;
  <a href="#手机竖屏模式">手机竖屏模式</a>
  &nbsp;·&nbsp;
  <a href="#多任务布局">12 种多任务布局</a>
  &nbsp;·&nbsp;
  <a href="#3-步快速上手">3 步快速上手</a>
  &nbsp;·&nbsp;
  <a href="#兼容性与更新">兼容性</a>
</p>

<br />

<img src="docs/screens/default.webp" alt="纸飞工作台默认界面" width="92%" />

<sub>小米平板 7S Pro 实机截图 · 左侧实时卡片栏，右侧全尺寸主应用，底部 Dock 快速切换与添加应用</sub>

</div>

<br />

## 为什么选择纸飞工作台

| 特性 | 实际体验 |
| --- | --- |
| **实时卡片，无感换主** | 侧栏与顶部卡片均呈现应用真实画面；轻点即可平滑切为主应用，原应用退回卡片栏继续保留现场，不重启、不重载。 |
| **平板 & 手机双形态** | 平板与横屏采用沉浸透视侧栏；手机竖屏自动切换为**顶部横排卡片栏**，主应用全宽 1:1 铺满，单手操作同样顺手。 |
| **灵活分屏 & 视口适配** | 拖拽侧卡直达分屏，支持自由移动缩放与 **12 种多任务布局**；锁竖屏应用在横屏自动以无黑边圆角竖窗居中，支持四档比例与三档字号。 |
| **高刷跟手 & 跨应用归位** | Android 14+ 自有虚拟屏对齐物理主屏高刷（实测 144 / 240 Hz）；应用内跳转拉起工作台另一应用时自动归位并切为主卡。 |
| **应用组合 & 分身独立运行** | 把常用多应用工作流存成组合，支持桌面快捷方式一键拉起；支持系统分身应用独立识别、同台运行与持久化保存。 |
| **免 Root 激活 & 应用内升级** | 通过本机无线 ADB、USB 或 Shizuku 激活，无需 Root；V1.1.0 起支持在 App 内直接检查、下载并校验 GitHub 正式版更新。 |

---

## 平板工作台：把空间留给正在做的事

默认侧栏方便随时预览后台应用动态；横屏写作、阅读或追剧时，可将侧栏收紧为**紧凑**或**仅图标**，把更多宽度释放给主应用。

<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/compact.webp"><img src="docs/screens/compact.webp" alt="紧凑侧栏" /></a><br />
      <sub><strong>紧凑侧栏</strong> · 缩小预览宽度，释放主区空间</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/icons.webp"><img src="docs/screens/icons.webp" alt="仅图标侧栏" /></a><br />
      <sub><strong>仅图标侧栏</strong> · 仅保留快捷图标入口，视野最大化</sub>
    </td>
  </tr>
</table>

Dock 可按需隐藏或自动收起，所有常用开关（「侧栏保持活跃」「工作台全屏」「多任务」「多指手势」）均全局持久化记忆。关闭「侧栏保持活跃」后，侧卡会暂停后台活动并保留最后一帧画面，再次点按瞬间恢复。

<div align="center">
  <a href="docs/screens/hide-dock.webp"><img src="docs/screens/hide-dock.webp" alt="隐藏 Dock" width="90%" /></a><br />
  <sub>隐藏 Dock 后的沉浸主区体验</sub>
</div>

---

## 手机竖屏模式

在手机竖屏等窄屏场景下，工作台默认自动启用**顶部横向卡片栏**，彻底告别左右挤压：

- **全宽 1:1 主视野**：主应用占满屏幕宽度，隐藏 Dock 后纵向直达底部，几乎零多余留白。
- **直觉单手手势**：顶部卡片栏左右滑动切换、**轻点无感换主**、**向下拖入主区直接上下分屏**、**向上滑出移除卡片**；主卡顶缘正中提供紧凑的 `···` 菜单胶囊。
- **自动随横竖屏切换**：手机旋转至横屏或使用平板时自动保持原有左右侧栏，也可在「外观与比例」中随时手动切换。

<div align="center">
<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/phone-top-rail-full.webp"><img src="docs/screens/phone-top-rail-full.webp" alt="手机竖屏隐藏 Dock 满屏形态" width="300" /></a><br />
      <sub><strong>隐藏 Dock · 纵向满屏</strong></sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/phone-top-rail-dock.webp"><img src="docs/screens/phone-top-rail-dock.webp" alt="手机竖屏带 Dock 完整形态" width="300" /></a><br />
      <sub><strong>带 Dock · 多卡实时预览</strong></sub>
    </td>
  </tr>
</table>
</div>

---

## 在主区同时用几个应用

- **拖拽即分屏**：把侧卡或顶部卡片直接拖进主区即可合成分屏，拖动中间分隔条实时重分配宽度；切换其他应用时，整组分屏会一起退回卡片栏。
- **自由窗口**：切换到自由布局后，可像桌面系统一样分别移动、缩放与层叠多个应用窗口。
- **锁竖屏应用无黑边适配**：横屏下自动以 `9:16` / `3:4` 圆角竖窗居中呈现；长按 Dock 应用图标可随时调节四档窗口比例与三档内容大小。
- **跨应用跳转自动归位**：在一个应用里点击链接拉起工作台中的另一张卡片时，目标任务会自动归位并切为主窗口，原应用优雅退回侧栏。

<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/split.webp"><img src="docs/screens/split.webp" alt="并排分屏" /></a><br />
      <sub><strong>并排分屏</strong> · 拖入主区即合为一组</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/split-resized.webp"><img src="docs/screens/split-resized.webp" alt="拖动后重新分配宽度" /></a><br />
      <sub><strong>实时调比例</strong> · 拖动分隔条画面即时跟随</sub>
    </td>
  </tr>
</table>

<div align="center">
  <a href="docs/screens/freeform.webp"><img src="docs/screens/freeform.webp" alt="自由窗口布局" width="90%" /></a><br />
  <sub>自由窗口模式 · 多个应用独立移动与缩放</sub>
</div>

---

## 多任务布局

点击左上角多任务图标即可进入平铺多任务，直接操作屏幕上的每一个窗口；通过 Dock 右侧的布局按钮可在双窗、三窗、四窗的 **12 种网格布局**间一键切换。

<table>
  <tr>
    <td align="center" width="33%"><a href="docs/screens/two-columns.webp"><img src="docs/screens/two-columns.webp" alt="左右双分" /></a><br /><sub>左右双分</sub></td>
    <td align="center" width="33%"><a href="docs/screens/three-left.webp"><img src="docs/screens/three-left.webp" alt="左一右二" /></a><br /><sub>左一右二</sub></td>
    <td align="center" width="33%"><a href="docs/screens/four-grid.webp"><img src="docs/screens/four-grid.webp" alt="四宫格" /></a><br /><sub>四宫格</sub></td>
  </tr>
</table>

<details>
<summary><strong>展开查看全部 12 种多任务布局预览</strong>（点击图片可放大）</summary>

<br />

| 左右双分 | 上下双分 |
| :---: | :---: |
| [![左右双分](docs/screens/two-columns.webp)](docs/screens/two-columns.webp) | [![上下双分](docs/screens/two-rows.webp)](docs/screens/two-rows.webp) |

| 左一右二 | 左二右一 | 三列并排 |
| :---: | :---: | :---: |
| [![左一右二](docs/screens/three-left.webp)](docs/screens/three-left.webp) | [![左二右一](docs/screens/three-right.webp)](docs/screens/three-right.webp) | [![三列并排](docs/screens/three-columns.webp)](docs/screens/three-columns.webp) |

| 上一下二 | 上二下一 | 四宫格 |
| :---: | :---: | :---: |
| [![上一下二](docs/screens/three-top.webp)](docs/screens/three-top.webp) | [![上二下一](docs/screens/three-bottom.webp)](docs/screens/three-bottom.webp) | [![四宫格](docs/screens/four-grid.webp)](docs/screens/four-grid.webp) |

| 上三下一 | 上一下三 | 左一右三 | 左三右一 |
| :---: | :---: | :---: | :---: |
| [![上三下一](docs/screens/four-top-three.webp)](docs/screens/four-top-three.webp) | [![上一下三](docs/screens/four-bottom-three.webp)](docs/screens/four-bottom-three.webp) | [![左一右三](docs/screens/four-right-three.webp)](docs/screens/four-right-three.webp) | [![左三右一](docs/screens/four-left-three.webp)](docs/screens/four-left-three.webp) |

</details>

---

## 应用组合与桌面快捷方式

把经常配合使用的应用（例如视频 + 笔记 + 聊天）保存为组合。下次在启动页点一下就能同时拉起整套工作区，还可以把常用组合固定到系统桌面快捷方式。

<div align="center">
  <a href="docs/screens/combinations.webp"><img src="docs/screens/combinations.webp" alt="应用组合与启动页" width="90%" /></a><br />
  <sub>启动页直接展示上次工作台与已保存的应用组合</sub>
</div>

---

## 3 步快速上手

> [!NOTE]
> 系统要求 **Android 11 及以上**，无线 / USB 激活全程**无需 Root**，配对与连接仅限本机回环地址。

1. **安装应用**：前往 [GitHub Releases](https://github.com/businiaoyo/paperfly-stage/releases/latest) 下载最新 `OpenWorkbench-*-public-debug.apk` 并安装。
2. **本机无线配对**：打开工作台进入「无线激活」→ 在系统开发者选项中开启「无线调试」并选择「使用配对码配对设备」→ 下拉通知栏在激活通知中输入 6 位配对码（若看不到通知，可分屏在「高级选项」手动输入）。
3. **进入工作台**：返回确认服务已连接后即可添加应用；重启设备或覆盖安装后，直接使用已配对身份一键重连即可。

> [!IMPORTANT]
> - **小米 / Redmi / MIUI 用户**：请在开发者选项中同时开启 **「USB 调试」** 与 **「USB 调试（安全设置）」**，否则应用可以显示画面但无法接收触摸或返回输入。
> - **荣耀 / 华为用户**：请开启 **「仅充电模式下允许 ADB 调试」**，避免拔线后调试服务停止。

<details>
<summary><strong>其他激活方式与进阶选项</strong>（USB 脚本 / Shizuku / Root）</summary>

- **USB 电脑激活**：连接电脑后运行 [macOS USB 激活脚本](scripts/activate-usb.command)。
- **Shizuku 激活**：已安装 Shizuku 13+ 的主用户可在激活页直接选择 Shizuku 方式。
- **Root 激活**：已 Root 的 Android 14+ 主用户可直接通过现有 Root 管理器授权启动。
- **自动导入后台应用**：空工作台默认打开应用选择器；如需自动带入最近的后台应用，可在管理首页「帮助与设置」中开启「自动添加后台应用」。

</details>

---

## 兼容性与更新

- **已验证设备**：开发期间已在荣耀平板、小米平板 7 / 8 系列、REDMI 手机、OPPO / 一加设备与联想小新平板 Pro GT 上验证过核心场景。
- **系统差异说明**：不同厂商 ROM 与应用本身会影响软键盘、旋转及窗口尺寸响应（例如荣耀部分设备的微信全屏会保持原生比例，可能留边）；每版实测边界详见对应的 GitHub Release 说明。
- **应用内在线更新**：V1.1.0 及以上版本可在「管理首页 → 帮助与设置 → 软件更新」直接检查、下载并校验 GitHub 正式版，覆盖安装完整保留原工作台配置与已保存组合。

---

## 从源码构建与项目结构

准备 **JDK 17** 与 **Android SDK Platform 34**，将 `ANDROID_HOME` 指向 SDK 目录，在项目根目录执行：

```sh
python3 scripts/check-architecture.py
./gradlew :app:testDebugUnitTest :wireless-adb:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

| 核心入口 | 职责说明 |
| --- | --- |
| [`model`](app/src/main/java/cn/paperfly/workbench/model) · [`data`](app/src/main/java/cn/paperfly/workbench/data) | 纯 Java 配置模型、稳定身份、草稿与保存组合的持久化及 schema 迁移 |
| [`StageLayout.java`](app/src/main/java/cn/paperfly/workbench/StageLayout.java) · [`CardSession.java`](app/src/main/java/cn/paperfly/workbench/CardSession.java) | 工作台几何规则（侧栏 / 手机顶部栏 / 分屏）、卡片归属、焦点与合并拆分 |
| [`WorkbenchService.java`](app/src/main/java/cn/paperfly/workbench/WorkbenchService.java) | 自有虚拟显示器生命周期管理、任务归属校验与有序输入投递 |
| [`third_party/libadb-android-bc`](third_party/libadb-android-bc/UPSTREAM.md) | 本机无线 ADB 配对、连接与协议单测（含上游版本与许可说明） |
