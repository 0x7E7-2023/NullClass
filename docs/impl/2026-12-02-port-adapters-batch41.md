# 移植上游教务适配器（批次四十一 · 5 所新校）

上游快照 `30a1a15`（2026-12-01，与批次三十九/四十同一只读快照）。
内置 251 → 256，库索引版本 `2026.12.02.3`（库文件总数 5126 个，仍在客户端 8192 条目上限内）。
本批由 `adapter-porter` 子代理并行移植，每件配一个独立 `adapter-reviewer` 复审，发现问题退回原代理返工并通过复核后完成集成与全量回归。

## 新校

| key | 学校 | 上游（作者 / 提交） | 平台 / 模板 | 本校特有行为 |
|---|---|---|---|---|
| `cqjtu` | 重庆交通大学 | `CQJTU/cqjtu.js`（`烛谛`，`1fe584c`） | 强智 `jsxsd` `#timetable` 纯 DOM / 模板 `ylnu`·`fspt` | 零请求纯 DOM 提取并彻底删除 `.userInfo` 姓名读取；同时支持 `tbody > tr` 与无 `tbody` 的 `table > tr`；`div.kbcontent` 优先非隐藏块、全 `display:none` 时回落读取；`th` 按 `(1,2小节)` 与 `HH:mm-HH:mm` 公式推算节次时间，缺失/非法时省略 `periodTimes` 并提醒；`weeksIn` 支持整串末尾 `(单周)`/`(双周)` 全局作用于前段区间 |
| `whcb` | 武汉船舶职业技术学院 | `WHCB/WHCB.js`（`一丝不旺`，`1fe584c`） | 金智 EMAP `jwapp` 纯 DOM（`.mtt_arrange_item`）/ 模板 `hrbeu`·`ylnu` | 零请求纯 DOM 扫描 `td[data-role="item"]`；入口守卫拦截 `authserver`、可见密码框（含同源 iframe）与 SPA `#/login`；课名剥离尾部 `[...]` 编码；`data-begin-unit`/`end-unit` 为 `1-1` 或缺失时从 `rawRoom` 回落提节次并防 `3-204` 数字教室误吞；内置 12 节表（08:10–20:40）与 H3 顺推 |
| `mysy` | 绵阳师范学院 | `MYSY/mysy.js`（`Guzheng3`，`65cb4b1`） | 强智 `#kbtable` 纯 DOM（`Frame1`）/ 模板 `ylnu`·`fspt` | 精确匹配主机 `jw.mtc.edu.cn`（拒绝其他 `*.mtc.edu.cn`），去掉上游 15 秒/800ms 人工等待；按 `document` → `Frame1` → 递归 iframe 定位 `#kbtable`；优先从 `tr th[rowspan]` 动态生成并校验节次时间，空或非法回落上游 13 节表（08:00–21:25）；兼容 `待定` 转 `null`、多课 `/-{5,}/` 切分与缺省 `id` 回落表格列 |
| `jdzvua` | 景德镇艺术职业大学 | `JDZVUA/jdzvua.js`（`Haooz`，`cd38011`） | 树维 `#manualArrangeCourseTable` `td[id^="TD"]` DOM / 模板 `xyafu`·`ahzyygz` | 零请求递归同源 `iframe`/`frame` 采集 `td[id^="TD"]`；解码 `TD{n}_` 与 `;` 交替对并放宽 `>10` 节限制按 H3 顺推；归一 `(景艺`/`(景艺))` 地点括号；双楼栋 10 节表按覆盖课程数选用 08:20 起（A 组 10 栋）或 08:00 起（B 组 13 栋），混入另一组楼栋时出 10~20 分钟差时提醒 |
| `fafu` | 福建农林大学 | `FAFU/FAFU.js`（`Haooz`，`264f154`） | 经典正方 HTML 课表网格 DOM / 模板 `xyafu`·`ahzyygz` | 零请求递归同源 `iframe`/`frame` 定位含「上午」「第1节」「星期X」的可见课表；放行 `default2.aspx` 登录后页、拦截 `default2.aspx` 登录表单；`getBoundingClientRect()` 几何列匹配并支持宽为 0 时逻辑列 `colIndex` 回落；兼容 4 行块与缺地点 3 行块、`第1,2,4节` 非连续拆段及 `|2节/周` 剥离；内置 12 节表（08:00–20:50） |

## 复审与修正

每件由独立 `adapter-reviewer` 复审：
- `whcb`、`jdzvua`、`mysy`：复审零缺陷。
- `fafu`（1 条，原代理返工并复核零缺陷）：
  1. `extract.js` 第 233 行 `readSelectOption` 第二循环误检查 `items[i].el.selected`，由于浏览器对无 `selected` 属性的 `<select>` 默认令第 0 项 `selected === true`，导致 `source: 'first'` 不可达；改为只查 `defaultSelected` 与 `hasAttribute('selected')`，在 `smoke.py` 新增 `no-selected-first` 场景（12/12 OK）并校准 `AUDIT.md`。
- `cqjtu`（4 条，原代理返工并复核零缺陷）：
  1. `parse.js` `weeksIn`（第 401 行）未将整串末尾 `(单周)`/`(双周)`（如上游 `cqjtu.js` 第 16 行的 `"1-9,11-16(单周)[01-02节]"`）作用于前面的区间 `"1-9"`，导致前段错成 `ALL`；新增整串末尾单双识别与全局应用，在 `weeks-forms` 补用例并做 `M6` 变异测试捕获；
  2. `extract.js` `remarksOf`（第 416 行）读取 `cells[c + 1]` 前未校验 `!hiddenChain(cells[c + 1], 'TABLE') && !hasCourseDetail(cells[c + 1])`，已补校验并在 `smoke.py` 加隐藏备注 `HIDDEN-REMARK-SECRET` 不泄漏检查及 `M7` 变异测试；
  3. `manifest.json` 第 17、22 行 `basic`（合并为 `1-6` 与 `5-8`）与 `no-tbody-and-hidden-kb`（`[04节]`）描述与实际 fixture 不一致，已修正；
  4. `AUDIT.md` 行数与行号校准（`extract.js` 541 行、`parse.js` 1320 行、入口守卫 513–520 及 `basic` 合并描述）。

## 验证

- 单项自检 `node D:/NullClass/.test/port-batch5/tools/check.js D:/NullClass/jw-adapters/<key>` 5 件全 `RESULT: PASS`：`cqjtu` 10 对、`whcb` 8 对、`mysy` 9 对、`jdzvua` 8 对、`fafu` 8 对（共 43 对）。
- 浏览器冒烟（`$env:NC_PW_CHANNEL='msedge'`，Playwright 假教务站不联网）5 件全 `OK`：`cqjtu` 13/13、`whcb` 10/10、`mysy` 12/12、`jdzvua` 13/13、`fafu` 12/12（共 60 场景）。
- 变异测试：5 件均在 `%TEMP%/<key>-port41/` 副本执行并清理验证不存在（`cqjtu` 7 处、`whcb` 5 处、`mysy` 5 处、`jdzvua` 4 处、`fafu` 5 处），全部变红捕获。
- 集成检查 `python -I -X utf8 D:/NullClass/.test/port-batch41/integ41.py`：`index version 2026.12.02.3 entries 256 dirs 256 missing-in-index [] missing-dir [] dup 0 total_files 5126`，`BAD 0`。
- 完整回归门 `.\gradlew.bat :importer:test --rerun`：`BUILD SUCCESSFUL in 33s`（256 个目录与 `index.json` 一致、manifest/initial/ES5/内置资源一致性与全部 fixture Rhino 实跑归一化全过）。
- 临时目录 `*-port41` 已全部清理；主仓库与 `jw-adapters/` 未执行 `git commit`/`git push`，原有未提交改动未触碰。

## 未验证风险

- 5 所学校均无本校真实教务账号，未在真实校园网/统一认证/真机 WebView 环境实测，全部页面结构、DOM 选择器与兜底节次时间均依据上游脚本推演（各件 `AUDIT.md` 已逐条列明）。
