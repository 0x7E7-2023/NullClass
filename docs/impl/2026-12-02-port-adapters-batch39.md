# 移植上游教务适配器（批次三十九 · 5 所新校 + 1 件跟进）

上游快照 `30a1a15`（`f83288e` → `30a1a15`，2026-12-02 重新克隆并固定到 `30a1a15`，新增 NYIST / DJTU / FZACC / YLNU 并更新 GDPU）。
内置 241 → 246，库索引版本 `2026.12.02.1`（库文件总数 4922 个，仍在客户端 8192 条目上限内）。
本批由 `adapter-porter` 子代理并行移植与跟进，每件配一个独立 `adapter-reviewer` 复审，主调度逐条核对后通知原代理返工修复并核验、集成。

## 新校

| key | 学校 | 上游（作者 / 提交） | 平台 / 模板 | 本校特有行为 |
|---|---|---|---|---|
| `nyist` | 南阳理工学院 | `NYIST/nyist.js`（阿巴怪，`c7f2965`） | 超星 `/admin/pkgl/xskb` / 模板 `ccsut` | `/admin` 首页有假 32 位 `#xhid`（会 `ret=-1`），仅在课表页且三元素齐全时读当前页，否则必抓 `queryKbForXsd` 的 86 位 `#xhid`；不弹窗选校区；`tmc` 多 `<a>` 去重并以 `、` 拼接；兜底 10 节表（第 5-6、7-8 节零课间，`prevEnd <= curStart`） |
| `djtu` | 大连交通大学 | `DJTU/djtu_01.js`（LoreHan64，`6f806ec`） | 清华综合 `/academic/`（GBK）/ 模板 `imut` | 课程来自 `currcourse.jsdo`（不请求带参写状态页）；`termid` `'2'=秋/'1'=春`；`__ncSelect` 问沙河口/旅顺口校区，仅沙河口才请求 `showTimetable.do`；周课表按真实日历校验 + UTC 倒推开学日；两校区 11 节兜底表 |
| `fzacc` | 福州英华职业学院 | `FZACC/fzacc_01.js`（Panda君，`d8ffd61`） | 青果教务 v2 / 模板 `tsu` | 从 `pathname` 推目录前缀（兜底 `/fzyhjw/`）；`showYearTerm.action` 取 `xn`/`xqM`/`userCode`；课表按 `table` 末尾 7 格提取；V14 与 `SchoolCalendar.show.jsp` 双级取开学日；无硬编码节次表（V14 不可用且 `<=12` 节时省略 `periodTimes` 用默认 12 节，`>12` 节按 H3 顺推） |
| `ylnu` | 伊犁师范大学 | `YLNU/ylnu_01.js`（RunRunxka，`eccf4e5`） | 强智 `jsxsd`（`jxzl_query` + `xskb_list.do`）/ 模板 `fspt`·`wit` | 定位 `table#timetable`，优先取含周次/教师的 `div.kbcontent`（不查自身 `display:none`，不因缺教师丢课），`/-{5,}/` 多段保留无 `title` `<font>` 课名；无饭点阻断合并；新疆 10 节表（10:00–22:40），第 11 节顺推 `22:45-23:30`，第 12 节起越 23:59 停止 |
| `wynu` | 滇西科技师范学院 | `WYNU/wynu.js`（ZGxudQ，`300536d`） | 金智 ehall `wdkb` + `kbapp` 双模式 / 模板 `tjut`·`qjnu`·`neu` | 入口拒绝 `ciap` / 门户 `/new/index.html` / 可见密码框；`wdkb` 调课仅在新时间与原课全部合法匹配时才删原周次加新安排；`kbapp` `currentUser.do` 只单取 `welcomeInfo.xnxqdm`（零个人信息外泄）、并发 3 批抓前 30 周并设 20 秒总截止（超时进 `skippedWeeks`）；13 节兜底表 |

## 上游跟进

- `gdpu` 1.0.2 → 1.0.3（跟进 `095ab63`、`f2ad7fd`）：
  - `manifest.json`：`loginUrl` 切到 CAS 入口，`scheduleUrlHint` 切到直连课表页，`allowHosts` 放行 `["jwsys.gdpu.edu.cn", "webvpn.gdpu.edu.cn"]`，`author` 补充本校维护者 `morangsu`。
  - `extract.js`：支持直连 `jwsys`（含非课表页）、WebVPN 哈希（`/http/`、`/https/`、`/https-443/`）与 WebVPN 拼接（`/https://jwsys.gdpu.edu.cn`）三种前缀，CAS / 外校 / 登录路径 / 可见密码框零请求拦截；课表请求体补齐 `&kclxdm=`，`KB_FIELDS` 增加 `xqmc`，多校区先 `__ncSelect` 选 `xqh_id` 再调 `cxRjc`；校历改走 `GET`；加 8 秒超时。
  - `parse.js`：`weeksOf` 显式剥离 `周数[:：]` 与 `第`；`calendarInfo` 支持无 `zs`/`zsmc` 的纯日期数组；27 周含暑假校历按常规 20 周基准计（仅课表最晚周 >20 时抬高）并写明提醒。不跟 `deriveDurations`、选学期弹窗、缺字段丢课、校历失败阻断与拾光保存桥（已写进 `AUDIT.md`）。
  - 差分基线：1.0.2 原有 8 对 fixture 输出与 1.0.3 逐字节一致，新增 `calendar-summer-span`、`calendar-summer-raised`、`week-prefix-label` 共 11 对。

## 复审与修正

每件由独立 `adapter-reviewer` 复审：
- `nyist`、`fzacc`、`ylnu`、`gdpu`：复审零缺陷。
- `wynu`（2 条，原代理返工）：
  1. `schoolPeriodsKbapp` 遇到非「第 N 节」的休息行（如「午休」）时整张弃用节次表，改为跳过非编号行，仅对匹配到的节次行做连续性与时间校验（并在 `kbapp-basic` 补回归用例）；
  2. 无 `anchorText` 时 `extractWeekPrefix` 仅凭 `precededByComma` 续接后续数字块，会把「1-4周, 3-204」中的数字连字符教室吞进周次；收紧无 `[周单双]` 时的续接条件（含连字符且无后续逗号时不吞并、数值需在 `1..30`），在 `kbapp-partial` 与 `weeks-forms` 补用例并补做 3 处变异测试。
- `djtu`（1 条，原代理返工）：
  1. `weeksOf` 在裸前置单/双标记后紧跟带空格的括号单/双标记（`单1-8周(双) 9-16周`）时未剥离后段空格，导致孤立「双」向回并入前段；将前置规则放宽为 `/^(?:\([单双]|[单双])/` 并在后缀转写后补一次裸标记粘合，`weeks-forms` 补 `单1-8周(双) 9-16周`、`1-8周(单) 9-16周(双)`、`1-8(单) 9-16(双)` 并做变异测试验证。

## 留给下批（本批不动）

- `DLNU`（移动强智 `/njwhd/`）、`KUST`（昆明理工大学两校区两主机）、`GDCP_03`（库内已有 `gdcp` / `gdcp-cas`）。

## 验证

- 单项自检 `node D:/NullClass/.test/port-batch5/tools/check.js` 6 件全 `RESULT: PASS`：`nyist` 8 对、`djtu` 9 对、`fzacc` 8 对、`ylnu` 10 对、`wynu` 9 对、`gdpu` 11 对（共 55 对）。
- 浏览器冒烟（`$env:NC_PW_CHANNEL='msedge'`，Playwright 假教务站不联网）6 件全 `OK`：`nyist` 13/13、`djtu` 12/12、`fzacc` 20/20、`ylnu` 17/17、`wynu` 12/12、`gdpu` 16/16（共 90 场景）。
- 集成检查 `python -I -X utf8 D:/NullClass/.test/port-batch39/integ39.py`：`index version 2026.12.02.1 entries 246 dirs 246 missing-in-index [] missing-dir [] dup 0 total_files 4922`，`BAD 0`。
- 完整回归门 `.\gradlew.bat :importer:test --rerun`：`BUILD SUCCESSFUL`（246 个目录与 `index.json` 一致、manifest/initial/ES5/内置资源一致性与全部 fixture Rhino 实跑归一化全过）。
- 临时目录 `*-port39` 与本批 `review-*` 已清理；主仓库未作 `git commit`/`git push`，原有未提交修改未触碰。

## 未验证风险

- 6 所学校均无本校真实教务账号，未在真实校园网/统一认证/真机 WebView 环境实测，全部页面结构、接口返回形状与兜底节次时间均依据上游脚本推演（各件 `AUDIT.md` 已逐条列明）。
