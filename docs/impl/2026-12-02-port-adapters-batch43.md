# 移植上游教务适配器（批次四十三 · 5 所新校）

上游快照 `30a1a15`（2026-12-01，与批次三十九至四十二同一只读快照）。
内置 261 → 266，库索引版本 `2026.12.02.5`（库文件总数 5336 个，仍在客户端 8192 条目上限内）。
本批由 `adapter-porter` 子代理并行移植，每件配一个独立 `adapter-reviewer` 复审，发现问题退回原代理返工并通过复核后完成集成、集成自检与全量回归。

## 新校

| key | 学校 | 上游（作者 / 提交） | 平台 / 模板 | 本校特有行为 |
|---|---|---|---|---|
| `cmc` | 成都医学院 | `CMC/cmc_01.js`（`linlinli000`，`5bd3e09`） | 乘方教务 `week.page` + `getCalendarWeekDatas` / 模板 `lit`·`nenu` | 放行门户隐藏密码框与 `?loginFrom=portal`，拦截登录路由与同源可见 iframe 密码框；`#xnxqdm` 保留 `defaultSelected`/`first` 语义；并发补充可选 `getDatesOfWeek`（取第 1 周日期并校验合理性）与分页 `skrwDatas`（1..5 页，白名单仅提 4 个标签字段，丢弃学分与 PII，按 `kcrwdm` 拼 `(艺术)`/`(通识)`/`(专业)`）；去掉考试导入；`jxcdmc2` 按周拆地点（空前缀归 `不用场地`，漏周用主地点补并提醒）；校验 `businessHours`（剔除休息行、冲突回落）与行内 `qssj`/`jssj` 一致性，支持整串末尾单双周全局生效与满 20 条溢出计数 `total - 19` |
| `gztrc` | 铜仁学院 | `GZTRC/gztrc.js`（`Daoguan-king`，`1fe584c`） | 联奕科技教务（`17232` 端口）/ 模板 `hust`·`capu` | 严格校验 `gztrc.edu.cn:17232`（拒绝 `17230` 旧版与无端口页面）；从 `user=` Cookie 提取 `userName` 仅用于同源 POST `studentCourseSchedule` 且绝不输出；去掉选学期弹窗，并发拉取 `selectCurrentXnXq` 与 `selectXnXqListTy` 自动选定有效学期；保留 `weekCode`（`1→7, 2..7→1..6`），支持 `"1,2,5,6"` 非连续节次拆段后跨行合并（不同教师不合并）；内置 10 节表（`08:00–20:40`）并按 H3 顺推至第 13 节 `23:10`、第 14 节越 `23:59` 截停；支持 `ksrq` 周一对齐与完整周次/裸单双周解析 |
| `thdm` | 南昌科技职业大学 | `THDM/THDM_01.js`（`HOLLOWDREAM`，`80ba8f4`） | 联奕科技教务（`19995` 端口）/ 模板 `capu`·`hust` | 严格校验 `jw.tellhowedu.com:19995`；去掉硬编码学期/日期默认值，`selectCurrentXnXq` 失败按当前日期推算；`queryWeek` 过滤 1..30 有效周次，按每批 3 个并发（单请求 8s 超时、20s 总截止）请求 `studentCourseSchedule` 并去掉伪造请求头；修复块级 `timeCode` 错位问题（仅连续递增无冲突的单节 `1_1..N_N` 产出 `periodTimes`，块级 `1_2`/`3_4` 或残缺表省略并提醒，`maxPeriod > 12` 基于内置 12 节 H3 顺推）；空 `c.weeks` 回落 `[queryWeek]` |
| `fjnu` | 福建师范大学（研究生） | `FJNU/fjnu_01.js`（`Hui0069`，`fffe99b`） | `table#table1.timeTable` 纯 DOM / 模板 `nchu`·`fafu` | 绝对零网络请求；校验标准端口、`pathname` 与 SPA hash 登录路由及可见 `.el-loading-mask` 遮罩（隐藏遮罩放行）；递归同源框架采集 `table#table1.timeTable` 与 `input[placeholder="学期"]`（空白置 `null` 按 `now` 推算）；保留 `occupied` + `rowspan` + `.displaynone` 占位格校验，将第 8 列「自定」从整表拒绝改为跳过并带截短课名提醒；`校区`/`教室` 先过滤占位词再拼接；内置 12 节表（`08:20–22:00`）+ H3 顺推至 14 节（第 15 节越 `23:59` 截停） |
| `fjpit` | 福建信息职业技术学院 | `FJPIT/fjpit_01.js`（`Panda君`，`cc23003`） | 福信智慧教务 CORS 4 接口 / 模板 `capu`·`hust` | 严格 ES5 使用 `.forEach` 遍历 Vue Pinia `$pinia._s` 读取 `accessToken` 作 `ba-token`（禁入输出）并带 `server: 1`；去掉 5 分钟登录轮询与 `showAlert`，无 token 零请求立即报错；请求声明 `allowHosts: ["jw-api.fjpit.com"]` 的 CORS 接口（8s 超时）：`GET /semesters` → 并发 `POST /semesterConfig` + `POST /scheduleTime`（失败降级）→ 限并发 3 批/20s 上限 `POST /schedule`（余量 >5s 重试 1 次，过半周失败报错）；剔除午休/晚休等休息行并重编号 `nodeMap`（`/scheduleTime` 失败或校验非法时禁用 `nodeMap` 折算并回落） |

## 复审与修正

每件由独立 `adapter-reviewer` 复审：
- `cmc`、`thdm`、`fjnu`、`fjpit`：复审零缺陷。
- `gztrc`（1 条，原代理返工并复核零缺陷）：
  1. `parse.js` 第 315–316 行裸单双周前后缀正则仅匹配 `[单双]` 未兼容可选 `周` 字，且位于整串末尾全局单双识别之后，导致 `"2-16 双周"`、`"单周 1-8"`、`"1-8周 双周"`、`"1-9,11-16 双周"` 解析成 `ALL` 且无提醒；已扩展正则兼容 `周?` 并调整到整串末尾全局识别之前，在 `weeks-forms` 补充 4 个场景用例（`manifest.json` 同步），新增变异测试（`DIFF` / `RESULT: FAIL (1)`）捕获并复核零缺陷。

## 验证

- 单项自检 `node D:/NullClass/.test/port-batch5/tools/check.js D:/NullClass/jw-adapters/<key>` 5 件全 `RESULT: PASS`：`cmc` 8 对、`gztrc` 8 对、`thdm` 8 对、`fjnu` 8 对、`fjpit` 9 对（共 41 对）。
- 浏览器冒烟（`$env:NC_PW_CHANNEL='msedge'`，Playwright 假教务站不联网）5 件全 `OK`：`cmc` 23/23、`gztrc` 23/23、`thdm` 18/18、`fjnu` 12/12、`fjpit` 14/14（共 90 场景）。
- 变异测试：5 件均在 `%TEMP%/<key>-port43/` 副本执行并清理验证不存在（`cmc` 5 处、`gztrc` 6 处、`thdm` 5 处、`fjnu` 5 处、`fjpit` 5 处，共 26 处），全部变红捕获。
- 集成检查 `python -I -X utf8 D:/NullClass/.test/port-batch43/integ43.py`：`index version 2026.12.02.5 entries 266 dirs 266 missing-in-index [] missing-dir [] dup 0 total_files 5336`，`BAD 0`。
- 完整回归门 `.\gradlew.bat :importer:test --rerun`：`BUILD SUCCESSFUL in 46s`（266 个目录与 `index.json` 一致、manifest/initial/ES5/内置资源一致性与全部 fixture Rhino 实跑归一化全过）。
- 临时目录 `*-port43` 与本批 `review-*` 已全部清理；主仓库与 `jw-adapters/` 未执行 `git commit`/`git push`，原有未提交改动未触碰。

## 未验证风险

- 5 所学校均无本校真实教务账号，未在真实校园网/统一认证/真机 WebView 环境实测，全部页面结构、接口返回形状与兜底节次时间均依据上游脚本推演（各件 `AUDIT.md` 已逐条列明）。
