# 多课表管理

[接口定义](../app/src/main/kotlin/com/sconance/cugschedule/contract/Timetable.kt) · [联调测试](../app/src/test/kotlin/com/sconance/cugschedule/TimetableTest.kt)

## 列表与选择

读取 `state.catalog.tables`。每项含 id、name、campus 和 term。列表按创建顺序展示，使用 id 作为 key。每张表独立保存一份学期设置，包括开学日期、总周数和手动校准。使用 state.activeTableId 标记当前表，state.catalog.defaultId 标记启动默认表，两者可以不同。

点击卡片打开课表，点击编辑按钮修改配置。打开课表时执行 `onAction(ScheduleAction.SelectTable(table.id))`。切换后自动定位目标课表的当前教学周，清空上一张表的编辑反馈。请用 activeTableId 作为编辑器、选中日期和详情弹窗的状态键，切换时关闭旧表弹窗，不要沿用上一张表的课程 ID。新建或复制后会进入新表，默认表保持不变。启用「启动时恢复上次选择」后优先恢复上次打开的表，找不到时回退到默认表。

## 管理事件

以下每行对应一个独立操作。TableEdit、Campus 来自 contract 包，ScheduleAction 来自 presentation 包。startDate 为 LocalDate，count 为正整数。

```kotlin
onAction(ScheduleAction.EditTable(TableEdit.Create(name, startDate, count, Campus.FUTURE_CITY)))
onAction(ScheduleAction.EditTable(TableEdit.Rename(table.id, newName)))
onAction(ScheduleAction.EditTable(TableEdit.Copy(table.id, copyName)))
onAction(ScheduleAction.EditTable(TableEdit.SetDefault(table.id)))
onAction(ScheduleAction.EditTable(TableEdit.Delete(table.id)))
```

- 新建为空表。名称去掉首尾空格后不能为空，也不能与已有名称完全相同。重命名不改变 ID。
- 复制包含校区、学期、校准、课程、多组排课和全部调停补课记录。副本使用独立 ID，原课与变更的对应关系保留。按新课程 ID 迁移自定义颜色，复制背景、字号、节次高度及显示开关。背景图片共用应用内副本，后续更改设置互不影响。副本不自动关联考试表。
- 设置默认不强制跳转。删除前请展示课表名，提示会一并删除该表所有课程和变更记录，确认后再发送 Delete。清除该表的显示偏好，从考试表的 targets 移除该 ID，保留所有考试、手动修改记录及其余关联。
- 删除默认表时，最早创建的剩余课表成为默认。删除当前表时切到新的默认表。删除非当前表不会改变浏览周。
- 删除最后一张时，activeTableId、defaultId 和 term 均为空，content 为 NoTerms。保留新建入口，不要依赖 state.term 才显示新建按钮。下一张新建表自动成为默认。

## 操作反馈

观察 state.tableResult。Saving 期间禁用其他编辑和切表按钮；课程保存期间也应禁用课表管理操作。Saved.id 对应操作对象，删除时为已删除 ID。失败时保留输入。处理完反馈后调用 `onAction(ScheduleAction.ClearTableResult)`。

| TableIssue | 前端提示 |
| --- | --- |
| EMPTY_NAME | 请填写课表名称 |
| DUPLICATE_NAME | 这个名称已使用，请换一个 |
| INVALID_WEEKS | 学期总周数必须大于零 |
| NOT_FOUND | 找不到该课表，请重新选择 |
| STORAGE | 读写本地数据失败，请检查可用空间后重试 |

## 旧版升级与验收

旧版单表沿用原 ID 和课程文件，初始名为「我的课表」。首次保存目录时写入已读取的旧校区和学期。目录为空与从未创建目录分别处理，删完后不会重新导入旧表。Debug 与 Compact 共用目录及课程文件，Release 使用独立目录。首次加载学期列表时核对两套目录，清理旧版本已删除课表的显示设置与考试关联。

验收时可将南望山课表复制为未来城课表，在副本改校区、周次和教室，再切回原表检查未变。将副本设为默认，临时切回原表，选择启动时打开默认课表，重启后应打开副本。改为恢复上次打开的课表后，重启应回到最近选择的课表。删除副本后检查原表、调课记录和默认标记。
