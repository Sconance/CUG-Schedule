<h1 align="center">CUG 课程表</h1>

<p align="center">为中国地质大学（武汉）同学设计的 Android 课程表</p>

<p align="center">
  <img alt="Android 8.0 及以上" src="https://img.shields.io/badge/Android-8.0%2B-25865A?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-7F52FF?logo=kotlin&logoColor=white">
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/Jetpack%20Compose-2457A5?logo=jetpackcompose&logoColor=white">
  <a href="LICENSE"><img alt="MIT License" src="https://img.shields.io/badge/License-MIT-167B88"></a>
</p>

<p align="center">
  <a href="https://github.com/Sconance/CUG-Schedule/releases/download/v0.4.0-beta.9/CUG-Schedule-v0.4.0-beta.9.apk"><strong>下载 Beta 9</strong></a> ·
  <a href="https://github.com/Sconance/CUG-Schedule/releases">版本发布</a> ·
  <a href="#快速上手">快速上手</a> ·
  <a href="docs/import.md">导入指南</a> ·
  <a href="https://github.com/Sconance/CUG-Schedule/issues">问题反馈</a>
</p>

从教务系统导入课程和考试，在一张周课表里查看上课时间、教室和考场。南望山与未来城的课程可以排在同一天，每节课按所在校区的作息显示。导入后，离线也能查课。

| 经典课表 | 山岚玻璃 | 导入与同步 | 设置 |
| :---: | :---: | :---: | :---: |
| ![经典风格的七天课表](docs/screenshots/classic.png) | ![山岚背景与悬浮导航](docs/screenshots/glass.png) | ![教务课程、考试和 ICS 导入](docs/screenshots/import.png) | ![课表管理与显示设置](docs/screenshots/settings.png) |

## 查课快捷操作

- 点左上角周次，可按教学周或日历跳转。日历圆点标记课程和考试。
- 再点一次选中的日期，按时间查看当天课程和考试。长按课程可调课、停课、补课或编辑。
- 在「课程管理」中输入课程简称、教师、教室或课程代码。展开全部课次，点一行就能跳到当天。
- 课表可选自适应、紧凑一屏或自定义高度。教室名可精简显示，详情保留完整地点。

## 主要功能

- **双校区作息**　南望山校区按日期自动调整作息，未来城校区全年固定。同一门课的不同上课时段可以分别设置校区。
- **多张课表**　按学期新建或复制课表，设置开学日期和教学周数。副本保留课程、调课记录、背景、配色和排版，考试表可按需关联。删除课表时保留独立考试表。
- **调课与冲突检查**　支持单双周、自选周次和多个上课地点。单次调课、停课、补课都能撤销。课程与考试重叠时，按实际起止时间提示冲突。
- **教务增量同步**　课程优先按课程代码和教学班匹配。考试重复导入自动去重，时间、考场或座位号变化时可逐场确认，保留手动维护的记录。
- **考试安排**　可独立管理多张考试表，切换周视图和列表，也可将考试关联到课表，按实际日期和时间显示。
- **外观与分享**　经典和山岚玻璃两种风格均支持自定义背景、课程颜色和字号。可分享高清周课表图片，或将单周、整学期安排导出为 ICS 日历。
- **本地提醒**　可分别开启课前、考试、下一场考试倒计时与明日概览，支持多次提醒、课程单独设置、拖动字段排序和跨表去重。可在「设置 → 权限与后台运行」中检查权限并测试定时提醒。
- **学期统计**　查看学分、课程进度和待考场次。长按应用图标可查看今天、添加课程、查看考试或导入课表。
- **桌面小部件**　2×1 显示当前或下一节课，4×2 可从多张考试表中显示下一场考试。2×2 显示今日剩余和正在上的课，4×2 展示今日课程或近日课程，4×4 展示整周课表。点击小部件右上角「⋯」选择课表，调整字号、背景颜色、透明度和圆角。近日课程可显示从今天起的 1 至 7 天，本周课表可显示作息时间。

## 常用设置

- 在「课表显示」开启当前时间线、进行中高亮或已结束课程淡化，也可选择课程配色、调整卡片透明度和壁纸效果。
- 点击「＋」添加课程、考试或补课。在「设置」中管理课程、查看调课记录，在「⋮」中导入或分享课表。
- 点击左上角周次选择教学周或修改学期起始周。开学前显示「第0周 · 未开学」，结课后继续显示实际周次。
- 点击日期切换选中列，滑动翻周或从设置返回时保留选中日期。点击「今日」回到本周并选中当天。隐藏周末时，周六和周日点「今日」会临时显示周末。
- 在「设置 → 通用」选择校区。新建课表、教务和 ICS 导入新表时会预选该校区。已有课表和单独指定校区的课次保持原设置。
- 在「设置 → 外观与主题」切换风格，在「课表显示」修改当前课表的背景和排版。在「课程管理」点击课程旁的「配色」修改颜色。同名课程共用配色，默认色板交替使用冷暖色，超过 20 门时自动扩展。手动配色时可从 52 个色块中挑选，再调节色相、饱和度和亮度。

## 快速上手

[下载 CUG 课程表 Beta 9](https://github.com/Sconance/CUG-Schedule/releases/tag/v0.4.0-beta.9)，在 Android 8.0 及以上设备打开 APK 安装。

1. 点击「导入课表」，或从「⋮ → 导入与同步」进入教务导入。登录[地大信息门户](https://i.cug.edu.cn/)，进入「教务管理」。
2. 用底部「一键导入课表」或「一键导入考试」获取本学期安排。也可在「信息查询」里打开个人课表的表格视图或考试信息查询，查到结果后点「从当前导入」，应用会识别页面类型。
3. 选择新建或同步到已有表。新建时填写名称。新课表使用全局默认校区和学期配置的开学日期，默认 20 周，均可修改。
4. 新考试表独立保存。需要在课表里查看考试时，勾选要关联的课表。同步已有考试表会保留原关联。

也可以直接点课表上的 **＋** 手动添加课程，按节次或指定起止时间上课。也可从本地导入 `.ics` 文件。

## 版本与学期更新

首次打开可选择自动或手动检查版本和学期配置。Beta 用户可收到新版 Beta 和正式版，正式版用户只收到正式版。发现新版时可先阅读更新内容，点击「立即更新」即可在应用内下载安装包，并在校验通过后调用系统安装程序。进入「设置 → 关于」点击版本号可手动检查，也可指定更新源。自动检查成功后当天不再自动检查。开学日期可通过[学期配置](docs/updates.md)更新，只影响新建课表的预填值。

## 数据与隐私

在「设置 → 关于」可阅读[隐私政策](app/src/main/res/raw/privacy.txt)并更改自动检查偏好。课表、考试和显示偏好保存在设备本地。自动模式优先从 GitHub 获取公开版本、学期配置及安装包，失败时尝试 Gitee，不上传个人课表。教务登录在学校网页中完成，可读取当前页的查询结果，或通过已登录的教务页面查询本学期安排。进入「设置 → 清空缓存」可退出应用内教务登录，清除网页数据和分享临时文件，保留课表、考试和个人设置。

## 从源码构建

使用 JDK 21 和 Android SDK Platform 37.1。用 Android Studio 打开项目根目录，同步 Gradle 后运行 `app` 模块，或在终端执行以下命令。

```sh
git clone https://github.com/Sconance/CUG-Schedule.git
cd CUG-Schedule
./gradlew :app:assembleDebug
```

Windows PowerShell 下将最后一行换为 `.\gradlew.bat :app:assembleDebug`。安装包位于 `app/build/outputs/apk/debug/app-debug.apk`。

本地精简版使用 `./gradlew :app:assembleCompact` 构建，输出在 `app/build/outputs/apk/compact/`。精简版启用代码与资源压缩，使用本机调试签名和调试版数据目录。

## 反馈与贡献

欢迎通过 [Issues](https://github.com/Sconance/CUG-Schedule/issues) 反馈问题或提出建议。遇到导入异常时，请附上应用版本、Android 版本和复现步骤，截图前遮住姓名、学号和座位号。

参与开发可查阅[前端开发指南](docs/frontend.md)、[校区作息](docs/campus.md)、[学期管理](docs/term.md)、[课程管理](docs/courses.md)和[调停补课](docs/adjustments.md)。

## 许可证

本项目采用 [MIT License](LICENSE)。

Copyright © 2026 Sconance
