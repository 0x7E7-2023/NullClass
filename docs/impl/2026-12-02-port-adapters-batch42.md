# 移植上游教务适配器（批次四十二 · 5 所新校）

上游快照 `30a1a15`（2026-12-01，与批次三十九至四十一同一只读快照）。
内置 256 → 261，库索引版本 `2026.12.02.4`（库文件总数 5234 个，仍在客户端 8192 条目上限内）。
本批由 `adapter-porter` 子代理并行移植，每件配一个独立 `adapter-reviewer` 复审，发现问题退回原代理返工并通过复核后完成集成、集成自检修正与全量回归。

## 新校

| key | 学校 | 上游（作者 / 提交） | 平台 / 模板 | 本校特有行为 |
|---|---|---|---|---|
| `capu` | 成都航空职业技术大学 | `CAPU/capadap.js`（`Xuan-Xuann`，`1fe584c`） | 金智 EMAP `jwapp/sys/kbapp` 同源 4 接口 / 模板 `wynu`·`hrbeu` | 放行登录首页直取并零请求拦截 `/authserver`/`/login`/`/cas`/`#/login`/可见密码框（含同源 iframe）；同源相对路径 `8s` 超时 + 每批 3 周并发（20s 总截止）并补齐 9 维跨周去重键；跳过「午休」「0」等休息行，学校节次失效时省略 `periodTimes`（`maxPeriod > 12` 再按内置 12 节表 H3 顺推）；按 `cellWeekTeacherClassroomDetail` → `multiCourseTitleDetail`（滤班级行）→ `titleDetail` → 兜底四级解析与数字教室 `3-204` 防误吞 |
| `sicnu` | 四川师范大学 | `SICNU/school.js`（`llingqing`，`1fe584c`） | 树维 `for-std`（`get-data` GET）/ 模板 `kust`·`cwnu` | 支持 `202.115.194.60` 与 `zhxg.sicnu.edu.cn`，校验 `CONTEXT_PATH` 合法性并回落 `/student`；原生 `fetch`（去 `$.ajax`）+ `8s` 超时，`studentIds`/`personId` 仅进同源 `dataId` 参数绝不外泄；`readSelectOption` 仅认 `defaultSelected`/`hasAttribute('selected')`；内置 15 节表（08:10–21:35，第 7–8 节零课间）+ H3 顺推；完整保留多词教室、支持 `weekStartOnSunday` 周日起始对齐，无法解析行与缺排课文本课程记入 `warnings` |
| `nchu` | 南昌航空大学 | `NCHU/nchu.js`（`Haooz`，`a206a73`） | 强智新版 `.time-table table` `.item-box` 纯 DOM / 模板 `cqjtu`·`mysy` | 零请求递归同源 `iframe`/`frame` 定位可见 `.time-table table`（兼容 `tbody > tr` 与 `table > tr`），去掉上游 2000ms 人工等待；读取首可见 `<p>`、`.tch-name` 及紧邻可见 `segDiv` 的 `item3.png`/`item1.png`（无 `img` 时按含「周」与非周 `<span>` 兜底）；内置 11 节表（08:00–21:35），第 12–13 节按 H3 顺推（`21:40-22:25`、`22:30-23:15`）且第 14 节越 `23:59` 截停；`'未指定'` 等占位词转 `null` |
| `fosu` | 佛山大学 | `FOSU/fosu_01.js`（`e7g`，`1fe584c`） | 强智 `#kbtable` 纯 DOM / 模板 `mysy`·`cqjtu` | 零请求递归同源 `iframe`/`frame` 定位可见 `table#kbtable` 与 `select#xnxq01id`；严格排除 `div.kbcontent1` 并遵循 `div.kbcontent` 全部 `display:none` 时回落读取；保留 `[01-02]节` / `[01-02-03]节` / `[01-02节]` 从教室/周次提取覆盖节次并剥离；保留 `pendingCourse` 同名教师衔接并将悬空块记入 `warnings`；内置 14 节表（08:00–21:30）+ H3 顺推；开学日按 9 月/3 月第 2 个周一推算，总周数按全库口径默认 20 周 |
| `hust` | 华中科技大学 | `HUST/hust.js`（`Lucas04-nhr`，`1fe584c`） | HUB 系统 REST GET `/LsController/findNameCourse` / 模板 `dlnu`·`hrbeu` | 去掉选学期弹窗，按上游 `getDefaultTerm()` 规则自动计算当前学年学期（1 月归上年秋、2–7 月为春），单次同源 GET + `8s` 超时与 `opaqueredirect` 拦截；白名单仅提 `{ KCMC, tr: [{ XQS, QSJC, JSJC, QSZC, JSZC, XM, JSMC }] }`；将上游静默跳过的 `<待定>` 时段改为跳过并汇总提醒；开学日按 `09-01`/`02-20` 回退周一推算；`maxPeriod <= 12` 时省略 `periodTimes`，`>12` 按内置 12 节表（`08:00–22:00`）H3 顺推至第 14 节 |

## 复审与修正

每件由独立 `adapter-reviewer` 复审：
- `hust`、`fosu`、`capu`：复审零缺陷。
- `nchu`（1 条，原代理返工并复核零缺陷）：
  1. `manifest.json` 第 57 行 `select-first` 描述写为包含「无学期按 now 周一（2026-10-12）推算」，而 `fixtures/select-first.extracted.json` 实际传入了 `term`（`source: "first"`、`firstDay: "2026-09-07"`）；已修正 `select-first` 描述，并新增第 10 对独立手推 fixture `no-term-now`（`term: null`、`now: "2026-10-14"` → `firstDay: "2026-10-12"`）及 `M7` 变异测试，同步校准 `AUDIT.md`。
- `sicnu`（1 条，原代理返工并复核零缺陷）：
  1. `manifest.json` 第 44 行与 `AUDIT.md` 第 64 行描述 `no-meta-fallbacks` 「课表排到第 22 周抬高至 22 周」，但该用例同时包含 `28~35周` 课程，导致实际 `totalWeeks` 抬高为 `30`；已将超 30 周课程拆分至新增第 9 对 fixture `weeks-over-30`，使 `no-meta-fallbacks` 真实测试抬高至 `22` 周，并同步修正 `manifest.json` 与 `AUDIT.md`。
- 集成自检修正（`integ42.py` 拦截）：
  1. `hust/fixtures/overflow.extracted.json` 与 `overflow.expected.json` 中测试课程名 `"空数组课"` 在提醒输出中命中 `ux-writing` 禁用词「数组」，已改为 `"无安排课程"`，并重跑 `check.js` 与 `integ42.py` 通过。

## 验证

- 单项自检 `node D:/NullClass/.test/port-batch5/tools/check.js D:/NullClass/jw-adapters/<key>` 5 件全 `RESULT: PASS`：`capu` 8 对、`sicnu` 9 对、`nchu` 10 对、`fosu` 9 对、`hust` 8 对（共 44 对）。
- 浏览器冒烟（`$env:NC_PW_CHANNEL='msedge'`，Playwright 假教务站不联网）5 件全 `OK`：`capu` 12/12、`sicnu` 17/17、`nchu` 13/13、`fosu` 15/15、`hust` 21/21（共 78 场景）。
- 变异测试：5 件均在 `%TEMP%/<key>-port42/` 副本执行并清理验证不存在（`capu` 6 处、`sicnu` 6 处、`nchu` 7 处、`fosu` 6 处、`hust` 5 处，共 30 处），全部变红捕获。
- 集成检查 `python -I -X utf8 D:/NullClass/.test/port-batch42/integ42.py`：`index version 2026.12.02.4 entries 261 dirs 261 missing-in-index [] missing-dir [] dup 0 total_files 5234`，`BAD 0`。
- 完整回归门 `.\gradlew.bat :importer:test --rerun`：`BUILD SUCCESSFUL in 35s`（261 个目录与 `index.json` 一致、manifest/initial/ES5/内置资源一致性与全部 fixture Rhino 实跑归一化全过）。
- 临时目录 `*-port42` 与本批 `review-*` 已全部清理；主仓库与 `jw-adapters/` 未执行 `git commit`/`git push`，原有未提交改动未触碰。

## 未验证风险

- 5 所学校均无本校真实教务账号，未在真实校园网/统一认证/真机 WebView 环境实测，全部页面结构、接口返回形状与兜底节次时间均依据上游脚本推演（各件 `AUDIT.md` 已逐条列明）。
