# 移植上游教务适配器（批次四十四 · 5 所新校）

上游快照 `30a1a15`（2026-12-01，与批次三十九至四十三同一只读快照）。
内置 266 → 271，库索引版本 `2026.12.02.6`（库文件总数 5438 个，仍在客户端 8192 条目上限内）。
本批由 `adapter-porter` 子代理并行移植，每件配一个独立 `adapter-reviewer` 复审，发现问题退回原代理返工并通过复核后完成集成、集成自检与全量回归。

## 新校

| key | 学校 | 上游（作者 / 提交） | 平台 / 模板 | 本校特有行为 |
|---|---|---|---|---|
| `cust` | 长春理工大学（朝阳校区） | `CUST/cust_chaoyang.js`（`itdong`，`b8c3b4b`） | 融合课表 `kbpro` 同源 2 GET 接口 / 模板 `hust`·`gztrc` | 零请求入口守卫放行 `kbpro.cust.edu.cn` 标准端口与 `?loginFrom=portal`（过滤隐藏密码框，拦截登录路径、SPA `#/login` 与同源可见 iframe 密码框），去掉 `location.replace` 与 1000ms 人工延迟；`/Schedule/scheduleInfo` 对 `401`/`403`/HTML/`opaqueredirect` 立即报错、其余失败记 `infoFailed: true` 降级，`/Schedule/getSchedulejson` 必选校验数组；`weekDescription` 忽略第 0 位开学前周、下标 `i >= 1` 对应第 `i` 周（超 30 周截断/全超跳过）；教师按空白去重、展示保持首次出现顺序并以 `、` 拼接而合并键用排序集合；地点清洗 `[campus, buildingName, classroomName]` 全空置 `null`（不再写「未指定」）；内置朝阳校区 12 节表（`08:00–21:20`，含 9-10、11-12 零课间）支持合法 `beginTime`/`endTime` 覆盖并整表重校验，任一行非法或超 12 节整体回退默认 12 节表，超 12 节按 H3 顺推至第 15 节（第 16 节越 `23:59` 截停） |
| `cqut` | 重庆理工大学 | `CQUT/cqut_01.js`（`Dawn Drizzle`，`ff4ef8d`） | `/api/courseSchedule/*` 同源 POST JSON 接口 / 模板 `capu`·`fjpit` | 零请求入口守卫；`getUserInfo` 仅提取 `username`（内存局部变量 `userID` 零泄漏）与 `userCustomSetting.campusName`；并发 `listWeekEvents` 选定学期与 `getCampusTimeInfo`（无 `campusName` 或非鉴权失败降级 `timeSlotsFailed: true`，`401`/`403`/HTML/`opaqueredirect` 立即报错）；第 1 周后其余周次按每批 3 并发、8s 超时、20s 总截止（429/5xx 余量 >5s 重试 1 次，过半失败报错），每响应校验 `yearTerm` 一致性；`firstWeekDate`（`MM/DD`）结合 `yearTerm` 拼日期并回退对齐周一（缺失/非法按学期锚点或 `now` 推算）；非连续 `sessionList` 按连续整数段拆分后跨周合并，不同教师不合并 |
| `ysu` | 燕山大学（研究生） | `YSU/ysu_yjs.js`（`Haooz`，`4142b75`） | 燕山大学研究生管理系统同源 GET 2 接口 / 模板 `hust`·`gztrc` | 入口放行 `yjsxt.ysu.edu.cn` 标准端口（拒绝 `cer.ysu.edu.cn`）并声明 `allowHosts: ["yjsxt.ysu.edu.cn"]`；按 `cookie` → `localStorage` → `sessionStorage` 读 `satoken` 传请求头 `token` 且绝不输出；按当前日期推算 `inferredTerm`（1 月归上年秋、2–8 月为春），`setting/current` 鉴权失效阻断、其余异常降级；扩展去重键为 `courseName + teacher + classroomName + classTimeRange`，对 `classTimeRange` 按分号拆段并支持 `周X`/`星期X`、不连续节次拆段与完整周次（含裸单双 `周?`）；无校历必按学期锚点推算周一并提醒；`lessonConfig` 校验合法输出，缺失/非法在 `<=12` 节省略、`>12` 节按内置 12 节 H3 顺推 |
| `qhnu` | 青海师范大学（研究生） | `QHNU/qhnu_01.js`（`shixiaogaoya`，`a214870`） | 青海师大研究生教务 Bearer 分页 GET 2 接口 / 模板 `gztrc`·`jdzvua` | 入口放行 `yjsxt.qhnu.edu.cn` 标准端口（拒绝 `one.qhnu.edu.cn`）并声明 `allowHosts: ["yjsxt.qhnu.edu.cn"]`；单键读取 `localStorage['sys-auth-token']` 作 Bearer 头（绝不输出）；双分页接口设 `MAX_PAGES = 20` 与完整性校验，自动选 `sfdq === '0'` 或 `YYYY年(秋\|夏\|春)季学期` 最新项；从 `xqEntity` 取 `ksrq`/`jsrq`/`xqmc`（冲突提醒取首项）计算对齐周一与总周数；兼容 `lxfs` `0/1/2/3/4` 周次与 `sjms` `星期X...节` 不连续拆段（单条畸形跳过提醒）；按第 5 节后课程所属校区多数选用城北 10 节（`08:30–21:10`）或城西 9 节（`08:30–19:55`）作主表，混校区/未标明校区给出差时提醒，城西第 10 节及超末节按 H3 顺推并标明未确认 |
| `huat` | 湖北汽车工业学院 | `HUAT/HUAT.js`（`老考滤一下`，`e7d24a3`） | `neweas.huat.edu.cn` X-Token 同源 POST 2 接口 / 模板 `hust`·`xyafu` | 入口放行 `neweas.huat.edu.cn` 标准端口（拒绝 `cas.huat.edu.cn`）并声明 `allowHosts: ["neweas.huat.edu.cn"]`；读取存储/Cookie/`window` 令牌传 `X-Token` 头，本地 ES5 解码 JWT `sub` 入 `studId` 体并彻底删除上游 `getTokenDiagnostic()`（零令牌/零学号外泄）；自动选 `currYearTerm === 1`（否则首项）；校验 `beginDate` 回退周一（删除硬编码 `'2026-09-07'`），`beginWeek..endWeek` 算总周数；按学期自动切换夏季（14:30 起）与秋季（14:00 起）两套 11 节表并附提醒，超 11 节 H3 顺推至第 14 节；`未知教师`/`未知课程`/`未知教室` 改为缺课名计数跳过、教师与 `roomId` 占位词转 `null` |

## 本批不选

- `HBUE`（湖北经济学院）：上游 `adapters.yaml` 已将 `adapters` 置空，确认不可用且失去维护。
- `JUST`（江苏科技大学）：门户入口与 enlink WebVPN，校内直连教务主机尚待确认。
- `YIBINU`（宜宾学院）：含硬编码 HMAC 密钥及向隐藏 `iframe` 跨源读取实验平台 SSO 令牌逻辑，不符合安全规范。

## 复审与修正

每件由独立 `adapter-reviewer` 复审：
- `huat`、`ysu`：复审零缺陷。
- `cqut`（1 条，原代理返工并复核零缺陷）：
  1. `manifest.json` 第 37 行 `start-date-fallbacks` 描述写明包含「按学期锚点推算周一」，但 `fixtures/start-date-fallbacks.extracted.json` 实际传入空 `yearTerm=""` 与 `firstWeekDate=""` 并测按 `now` 推导与 `20→22` 周抬高（学期锚点分支落在 `placeholders-messy`）；已同步校准 `manifest.json` 描述与对应 fixtures 100% 一致。
- `cust`（2 条，原代理返工并复核零缺陷）：
  1. `manifest.json` 第 27 行 `timeslot-overrides-and-h3` 描述声称包含「冲突覆盖回退内置 12 节值」，但该场景已拆至 `timeslot-conflict-fallback`；已修正 `manifest.json` 两处描述；
  2. `parse.js` 第 700 行在格式异常或超 12 节边界覆盖触发 `overrideRejected = true` 时，原先仅在 `!isValidPeriodTable(periodTimes)` 时才重置默认 12 节表，导致合法与非法覆盖混排时未回退却发出「已回退为默认 12 节时间」提醒；已改为 `if (overrideRejected || !isValidPeriodTable(periodTimes))` 整体回退，并在 `timeslot-conflict-fallback` 补充混排回归用例、新增变异测试并校准 `AUDIT.md`。
- `qhnu`（2 条，原代理返工并复核零缺陷）：
  1. `manifest.json` 第 29 行 `weeks-modes-and-over30` 描述声称覆盖 `"lxfs 0-4 全部模式"`，但用例中缺少 `lxfs: "1"` 单周模式；已在 `weeks-modes-and-over30` 补充 `lxfs: "1"` 单周课程与期望结果，并新增 `mode === '1'` 变异测试验证捕获；
  2. `manifest.json` 第 49 行 `long-warnings` 描述声称超 20 字学期名进提醒截断，但该用例传入完整 `selectedSemester.xqmc`（`termInferred=false`）并未将该学期名写入提醒；已校准 `manifest.json` 描述与 `expected.json` 及 `AUDIT.md` 一致。

## 验证

- 单项自检 `node D:/NullClass/.test/port-batch5/tools/check.js D:/NullClass/jw-adapters/<key>` 5 件全 `RESULT: PASS`：`cust` 9 对、`cqut` 8 对、`ysu` 8 对、`qhnu` 8 对、`huat` 8 对（共 41 对）。
- 浏览器冒烟（`$env:NC_PW_CHANNEL='msedge'`，Playwright 假教务站不联网）5 件全 `OK`：`cust` 22/22、`cqut` 17/17、`ysu` 27/27、`qhnu` 29/29、`huat` 25/25（共 120 场景）。
- 变异测试：5 件均在 `%TEMP%/<key>-port44/` 副本执行并清理验证不存在（`cust` 6 处、`cqut` 5 处、`ysu` 6 处、`qhnu` 7 处、`huat` 5 处，共 29 处），全部变红捕获。
- 集成检查 `python -I -X utf8 D:/NullClass/.test/port-batch44/integ44.py`：`index version 2026.12.02.6 entries 271 dirs 271 missing-in-index [] missing-dir [] dup 0 total_files 5438`，`BAD 0`。
- 完整回归门 `.\gradlew.bat :importer:test --rerun`：`BUILD SUCCESSFUL in 44s`（271 个目录与 `index.json` 一致、manifest/initial/ES5/内置资源一致性与全部 fixture Rhino 实跑归一化全过）。
- 临时目录 `*-port44` 与本批 `review-{cust,cqut,ysu,qhnu,huat}` 已全部清理；主仓库与 `jw-adapters/` 未执行 `git commit`/`git push`，原有未提交改动未触碰。

## 未验证风险

- 5 所学校均无本校真实教务账号，未在真实校园网/统一身份认证/真机 WebView 环境实测，全部页面结构、接口返回形状与兜底节次时间均依据上游脚本推演（各件 `AUDIT.md` 已逐条列明）。
