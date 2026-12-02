# 移植上游教务适配器（批次四十 · 5 所新校）

上游快照 `30a1a15`（2026-12-01，与批次三十九同一快照，无新增跟进项）。
内置 246 → 251，库索引版本 `2026.12.02.2`（库文件总数 5020 个，仍在客户端 8192 条目上限内）。
本批由 `adapter-porter` 子代理并行移植，每件配一个独立 `adapter-reviewer` 复审，主调度逐条核对修正并完成集成与全量回归。

## 新校

| key | 学校 | 上游（作者 / 提交） | 平台 / 模板 | 本校特有行为 |
|---|---|---|---|---|
| `dlnu` | 大连民族大学 | `DLNU/dlnu.js`（`ZGxudQ`，`16b188a`） | 移动强智 `/njwhd/` REST / 模板 `cqu`·`tjut` | 从 `sessionStorage`/`localStorage` 读 `Token`/`token`/`access_token`/`Access-Token` 且仅进同源 `token` 请求头；自动选当前学期，多校区用 `__ncSelect` 问一次（取消或无桥回落首项并提醒）；`weekNoteDetail` 与 `classTime`（两节闭区间展开）；逐课 `startTime`/`endTIme`/`endTime` 与所选校区节次不一致时汇总提醒；内置开发区 / 金石滩 12 节表 |
| `kust` | 昆明理工大学 | `KUST/kust.js`（`ZGxudQ`，`056ca0a`） | 树维 `for-std`（`datum` + `print-data` 双路径）/ 模板 `cwnu`·`xauat` | 兼容呈贡 `jwctsp.kust.edu.cn` 与迎新 `cityjw.kust.edu.cn` 双主机；按唯一 `stdPersonId` 分流 `datum` 或 `print-data`（迎新无 `stdPersonId` 零请求拦截，呈贡 400/404/405/422 带 `dataId` 重试）；`datum` 按教师拆分且支持 ≤60 分钟近似匹配；`print` 按 `indexLessons` 核对 `lessonId`/`lessonCode`；跳过非正整数休息行；内置 13 节表 |
| `hrbeu` | 哈尔滨工程大学 | `HRBEU/hrbeu.js`（`penguinway`，`45fa0de`） | 金智 EMAP `jwapp/sys/wdkb`（7 POST）/ 模板 `tjut`·`qjnu`·`wynu` | 放行 `/jwapp/` 下门户与非登录页（含 `?loginFrom=portal` 与隐藏密码框）；课名兼容实验后缀 `SYXMMC` 与体育项目括号后缀 `TYXMDM_DISPLAY`；`jc.do` 增加相邻节次不重叠校验；调课记录先完全去重且新时间全部合法后再删原周次；内置 13 节表 |
| `xyafu` | 信阳农林学院 | `XYAFU/xyafu_01.js`（`glxgo`，`1fe584c`） | 青果教务 v2（根路径 `/`）/ 模板 `fzacc`·`tsu` | 优先查找同源 frame `#xnxq` 与 `#mytable`（均命中时零网络请求），否则 GET `xkjg.wdkb.jsp` 与 GBK/UTF-8 `wsxk.xskcb10319.jsp`；`xh` 解码仅拼入课表请求；按学期名/序号切换春夏（14:30 起）与秋冬（14:00 起）两套 10 节表；含 `[` 无课程 `div` 格输出 `rawLines` 兼顾单行与多行文本回落；开学日按学期锚点推算 |
| `ahzyygz` | 安徽中医药高等专科学校 | `AHZYYGZ/AHZYYGZ.js`（`glxgo`，`1fe584c`） | 青果教务 v2（`/ahzyygzjw/` 前缀）/ 模板 `fzacc`·`tsu` | HTTP/HTTPS 双协议支持，路径首段非 `/student` 时推导前缀（兜底 `/ahzyygzjw`）；放宽至 `cells.length >= 7`，`rawLines` 走 `timeIndices` 多行扫描与单行回落，缺课名跳过并提醒（不生成「未知课程」）；单套 12 节表（第 10-11 节 `20:00` 零课间，`prevEnd <= curStart`），第 13 节按 H3 顺推、第 14 节越 `23:59` 截停 |

## 复审与修正

每件由独立 `adapter-reviewer` 复审：
- `dlnu`、`kust`、`hrbeu`、`xyafu`：复审零缺陷。
- `ahzyygz`（1 条，主调度核实后直接修）：
  1. `manifest.json` 第 54 行 `overflow` 用例描述写为「触发 22 条提醒…另有 3 条…」，与实际 `parse.js` / `fixtures/overflow.expected.json`（触发 21 条、保留 19 条、第 20 条写「另有 2 条核对提示超出上限未显示…」）不一致，已修正为 21 条 / 另有 2 条。

## 本批不选与留给下批

- **不移植 `HBUE`（湖北经济学院）**：上游 `resources/HBUE/adapters.yaml` 已将 `adapters` 置空（`[]`），注释说明经上游 PR #918 确认无法使用且失去维护。
- **暂留 `JUST`（江苏科技大学）**：入口为门户 `my.just.edu.cn`，校外走 `client.v.just.edu.cn` enlink WebVPN，上游未给出校内直连教务主机名，待确认主机后再做无通配 `allowHosts` 适配。
- **`GDCP_03`**：库内已有 `gdcp` / `gdcp-cas`，暂不动。

## 验证

- 单项自检 `node D:/NullClass/.test/port-batch5/tools/check.js D:/NullClass/jw-adapters/<key>` 5 件全 `RESULT: PASS`：`dlnu` 7 对、`kust` 8 对、`hrbeu` 8 对、`xyafu` 8 对、`ahzyygz` 8 对（共 39 对）。
- 浏览器冒烟（`$env:NC_PW_CHANNEL='msedge'`，Playwright 假教务站不联网）5 件全 `OK`：`dlnu` 15/15、`kust` 16/16、`hrbeu` 13/13、`xyafu` 18/18（分两批 9/9 + 9/9）、`ahzyygz` 18/18（共 80 场景）。
- 变异测试：5 件均在 `%TEMP%/<key>-port40/` 副本执行并清理（`dlnu` 4 处、`kust` 5 处、`hrbeu` 6 处、`xyafu` 5 处、`ahzyygz` 5 处），全部变红捕获。
- 集成检查 `python -I -X utf8 D:/NullClass/.test/port-batch40/integ40.py`：`index version 2026.12.02.2 entries 251 dirs 251 missing-in-index [] missing-dir [] dup 0 total_files 5020`，`BAD 0`。
- 完整回归门 `.\gradlew.bat :importer:test --rerun`：`BUILD SUCCESSFUL in 30s`（251 个目录与 `index.json` 一致、manifest/initial/ES5/内置资源一致性与全部 fixture Rhino 实跑归一化全过）。
- 临时目录 `*-port40` 与 `review-*` 已全部清理；主仓库与 `jw-adapters/` 未执行 `git commit`/`git push`，原有未提交改动未触碰。

## 未验证风险

- 5 所学校均无本校真实教务账号，未在真实校园网/统一认证/真机 WebView 环境实测，全部页面结构、接口返回形状与兜底节次时间均依据上游脚本推演（各件 `AUDIT.md` 已逐条列明）。
