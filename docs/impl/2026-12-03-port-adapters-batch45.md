# 移植上游教务适配器（批次四十五 · 收官 7 所非 WebVPN 新校）

上游快照 `30a1a15`（2026-12-01，与批次三十九至四十四同一只读快照）。
内置 271 → 278，库索引版本 `2026.12.03.1`（库文件总数 5582 个，仍在客户端 8192 条目上限内）。
本批由 7 个 `adapter-porter` 子代理并行移植，每件配一个独立 `adapter-reviewer` 复审，发现问题退回原代理返工并通过复核后完成集成、集成自检与全量回归。至此上游非 WebVPN / 非排除清单的可移植教务适配器已全部完成。

## 新校

| key | 学校 | 上游（作者 / 提交） | 平台 / 模板 | 本校特有行为 |
|---|---|---|---|---|
| `cqie` | 重庆工程学院 | `CQIE/cqie_01.js`（`haha12358`，`e78acad`） | `njw.cqie.edu.cn` Bearer 同源只读接口 / 模板 `qhnu`·`huat`·`cust` | 入口仅放行 `njw.cqie.edu.cn` 标准端口（拒绝 `i.cqie.edu.cn` 门户页）并声明 `allowHosts: ["njw.cqie.edu.cn"]`；从 `localStorage`/`sessionStorage` 读 `cqu_edu_ACCESS_TOKEN`/`cqu_edu_CURRENT_TOKEN` 作 Bearer 头（绝不输出）；删去 `user-switch-session` 写操作与全部弹窗；优先使用服务端 `curSessionId`；学号按 `USER_INFO`/`*_USER_INFO` → `/authserver/simple-user` 仅作内存局部变量零泄漏；主接口 `stu/schedule-detail` 空或非鉴权失败回退 `student/my-table-detail`；周次优先 `teachingWeekFormat` 兜底 0 基 `teachingWeek`；教师去 `[...]` 与 `-\d+` 工号且不同教师不合并；`timeSlots` 过滤非正整数休息行后整表校验（任一非法回退）并在 `<=12` 节省略、`>12` 节按内置 12 节 + H3 顺推至 `23:59` 截停 |
| `cquet` | 重庆电子科技职业大学 | `CQUET/cquet_01.js`（`Mutx666`，`1fe584c`） | 强智 `#kbtable` 零请求纯 DOM / 模板 `cqjtu`·`fosu`·`fjnu` | 绝对零网络请求；严格校验 `cquet.edu.cn` 与 `.cquet.edu.cn` 后缀标准端口（防 `evilcquet.edu.cn`）并去掉 20s 轮询；递归可见同源框架按上游权重评分择优，`div.kbcontent` 优先非隐藏、全 `display:none` 回落读取且不误杀内部 `<p>` 块；`#xnxq01id` 用 `readSelectOption`（不查 `el.selected`）；修复上游 `parseWeekText` 全局测单双导致 `1-8(单),9-16(双)(周)` 全空与 `parseSectionText` `min..max` 吞并 `[01-02-05-06节]` 两处 bug；`sectionHeader` 均分推导 `periodTimes` 并整表重校验，`<=12` 节省略、`>12` 节按内置 12 节 + H3 顺推至 `23:59` 截停 |
| `hnnu` | 淮南师范学院 | `HNNU/hnnu_01.js`（`Haooz`，`943eac2`） | `xxmh.hnnu.edu.cn` `X-Access-Token` 分批 GET 接口 / 模板 `cqut`·`ysu`·`huat` | 仅放行 `xxmh.hnnu.edu.cn` 标准端口，读取 `localStorage('token')` 作 `X-Access-Token`（缺失零请求阻断、令牌绝不输出）；`nowTerm` 缺 `termCode` 时按 `nowDate`/本地日期推算（2–7 月 `spring`，其余 `autumn`）并提醒；第 1–20 周每批 3 并发、8s 单超时、20s 总截止（429/5xx 余量 >5s 重试 1 次，`failedWeeks` >10 周报错否则降级）；修复上游 `day-startSection-name` 误并不同教师/教室/节次长度的缺陷，按 `(name, teacher)` 分组；`count` 空串回落 `[queryWeek]`；内置 11 节表（`08:00–21:05`）+ H3 顺推至第 14 节 `23:35`、第 15 节越 `23:59` 截停 |
| `jnmc` | 济宁医学院 | `JNMC/jnmc.js`（`yukoimi`，`2fd7de0`） | 乘方 `.action` 整学期 + 周课表分批 GET / 模板 `cmc`·`cqut`·`sicnu` | 放行 `210.44.16.13` 标准端口，去掉弹窗；`getXsgrbkList.action` 读 `#xnxqdm`（`readSelectOption`）→ `xsAllKbList.action` 正则提 `var kbxx=[...]` + `JSON.parse` → 按 `kbxx` 最大周（封顶 30）分批并发拉 `getKbRq.action`（3 并发、8s 单超时、20s 总截止，429/5xx 重试 1 次，非鉴权失败全记 `failedWeeks` 且全失败亦由 `kbxx` 完整兜底）；周课表保留按周换教室差异；修复上游 `jcdm2` `min..max` 吞并空节及 `"待定"`/`"未知"` 占位词（均改 `null`，教室 `\` 转 `/`）；纯 UTC 倒推第 1 周周一；内置 14 节表（`08:00–22:20`）+ H3 顺推至第 15 节 `23:10`、第 16 节越 `23:59` 截停 |
| `jxnu` | 江西师范大学 | `JXNU/JXNU.js`（`glxgo`，`1fe584c`） | `jwc.jxnu.edu.cn` `table.rows` 零请求纯 DOM / 模板 `fjnu`·`fafu` | 绝对零网络请求，去掉弹窗与 `outerHTML` 导出；递归同源可见框架定位前 3 行含「星期一」且 `>=7` 列可见表；完整 `column-pass` `rowspanActive` + `colSpan` 跳过隐藏行/格/子节点，保留换行读取 `periodLabelCol` 并支持方案 C 同行短节次与 `"晚上"`/`"晚自习"` → `[10,11,12]`、拆分非连续节次；兼容 `.title`+`p font` 与 `parseCellText`（`合班`/`教工`/去 `.\d+班`）双分支；页面无每门课周次时统一按 `1~20` 周导入并出清晰提醒；内置 12 节表（`08:00–21:20`）+ H3 顺推至第 15 节 `23:50`、第 16 节越 `23:59` 截停 |
| `scetop` | 四川托普信息技术职业学院 | `SCETOP/scetop_zf_legacy.js`（`psenY`，`dc5ecf1`） | 老版正方 GBK 三页只读合并 / 模板 `fafu`·`djtu`·`jdzvua` | 放行 `zf.scetop.com` 标准端口与已登录 `default2.aspx`（拦截登录表单），学号仅作内存局部变量；兼容 `(S(...))/` 无 Cookie 会话前缀与 GBK/UTF-8 双解码打分；按需通过 `__VIEWSTATE` 只读回发读取 `xskbcx.aspx`、`tjkbcx.aspx` 与 `xsxkqk.aspx`（仅白名单提 `{ name, courseType }`，严禁读取成绩/学分/学号）；精确执行选修取个人课表、必修优先班级课表且班级缺失必修由个人课表补齐，统计 `#DataGrid1`/`#Datagrid2` 未排课数；内置 A 区 10 节表（`08:30–20:05`）并对非 A 区第 3~4 节及周五第 5~8 节出差时提醒；超 10 节按标准 H3 先衔接内置 12 节表（11~12 节 `20:20–22:00`）再顺推第 13~14 节至 `23:40`、第 15 节越 `23:59` 截停 |
| `wbu` | 武汉商学院 | `WBU/wbu_02.js`（`HJWqa`，`17fe713`） | 超星 `sdpkkbList` 直连 + WebVPN 双入口与 DOM 回退 / 模板 `nyist`·`gdpu`·`dlnu` | 放行 `jwxt.wbu.edu.cn` 与 `webvpn.wbu.edu.cn`（`allowHosts: ["webvpn.wbu.edu.cn"]`，支持 `/admin/` 前前缀、哈希与拼接态并校验目标主机，拦截根路径）；非课表页自动 `getXqList` + `queryKbForXsd` 补抓（`xhid` 绝不泄漏）；多校区仅在 `maxSection` 内作息/开学日确有差异时弹一次 `__ncSelect`（取消或无桥回落并提醒）；API 空或非鉴权失败且已在课表页时回退可见 `Cell{day}{start}` DOM 与 `td[data-jcindex]`；`tmc` 多 `<a>` 以 `、` 拼接、剥离末尾 4+ 位工号、不同教师不合并；兼容 `zcstr`/`zc` 与「改」后缀、`jcsjszList` 跳休息行整表校验，缺失/非法在 `<=12` 节省略、`>12` 节按内置 12 节 + H3 顺推至 `23:59` 截停 |

## 留档不选清单（上游剩余未移植目录）

- `HBUE`（湖北经济学院）：上游 `adapters.yaml` 已将 `adapters` 置空，确认不可用且失去维护。
- `JUST`（江苏科技大学）：门户入口与 enlink WebVPN，校内直连教务主机尚待确认。
- `YIBINU`（宜宾学院）：含硬编码 HMAC 密钥及向隐藏 `iframe` 跨源读取实验平台 SSO 令牌逻辑，不符合安全规范。
- `HIIT`（河南信息科技学院）：批次四已排除（裸 IP + aTrust SSO 中转 + 请求 `stdInfoApply` 学籍信息）。
- 纯 WebVPN / iVPN / aTrust 入口学校（9 所）：`AEPU`、`CCZU`、`FJCPC`、`FVTI`、`GUIT`、`HIT`、`HQU`、`IMNC`、`SDJTU`。
- 通用工具与通用适配器（5 个目录）：`GLOBAL_TOOLS`、`chaoxing_jiaowu`、`qingguo_jiaowu`、`urp_jiaowu`、`zhengfang_jiaowu`。

## 复审与修正

每件由独立 `adapter-reviewer` 复审：
- `hnnu`、`jxnu`、`wbu`、`jnmc`：复审零缺陷。
- `cqie`（1 条，原代理返工并复核零缺陷）：
  1. `manifest.json` 第 39 行 `timeslots-invalid-and-h3` 用例描述写有「非法格式」，但 `fixtures/timeslots-invalid-and-h3.extracted.json` 实际仅测 `smallPeriod: 0` 休息行过滤与第 5/6 节重叠回退（`end <= start` 非法格式落在 `overflow`）；已校准 `manifest.json` 描述与对应 fixture 100% 一致，重跑 `check.js`（8/8 MATCH）与 `smoke.py`（34/34 OK）。
- `cquet`（1 条，原代理返工并复核零缺陷）：
  1. `extract.js` 第 320 行 `hiddenChainTo(p, box)` 在回落读取 `display:none` 的 `div.kbcontent` 时，先检查 `isHidden(cur)` 再判断 `cur === stopNode`，导致 `box` 自身被判隐藏、`pBlocks` 退化为 `[]`；已新增 `excludeStop` 参数调用 `hiddenChainTo(p, box, true)`，并在 `smoke.py` `sub-jw-no-tbody` 补充 `display:none` `div.kbcontent` 内双 `<p>` 块及隐藏 `<p style="display:none">` 不泄漏回归断言（`M8` 变异测试捕获），校准 `AUDIT.md` 行号后重跑 `check.js`（8/8 MATCH）与 `smoke.py`（17/17 OK）。
- `scetop`（1 条，原代理返工并复核零缺陷）：
  1. `AUDIT.md` 第 9 行引用的上游链接行号（`extract.js`/`parse.js` L5 误写为 L6）与 `JW_HOST = 'zf.scetop.com'` 行号（L32 误写为 L29）存在偏差；已修正并逐行核对全文总行数与函数行号，重跑 `check.js`（8/8 MATCH）。

## 验证

- 单项自检 `node D:/NullClass/.test/port-batch5/tools/check.js D:/NullClass/jw-adapters/<key>` 7 件全 `RESULT: PASS`：`cqie` 8 对、`cquet` 8 对、`hnnu` 8 对、`jnmc` 8 对、`jxnu` 8 对、`scetop` 8 对、`wbu` 10 对（共 58 对）。
- 浏览器冒烟（`$env:NC_PW_CHANNEL='msedge'`，Playwright 假教务站不联网）7 件全 `OK`：`cqie` 34/34、`cquet` 17/17、`hnnu` 17/17、`jnmc` 22/22、`jxnu` 12/12、`scetop` 17/17、`wbu` 34/34（共 153 场景）。
- 变异测试：7 件均在 `%TEMP%/<key>-port45/` 副本执行并清理验证不存在（`cqie` 7 处、`cquet` 8 处、`hnnu` 6 处、`jnmc` 6 处、`jxnu` 6 处、`scetop` 6 处、`wbu` 6 处，共 45 处），全部捕获变红。
- 集成检查 `python -I -X utf8 D:/NullClass/.test/port-batch45/integ45.py`：`index version 2026.12.03.1 entries 278 dirs 278 missing-in-index [] missing-dir [] dup 0 total_files 5582`，`BAD 0`。
- 临时目录验证：`%TEMP%/*-port45` 与 `%TEMP%/review-*` 已全部清理（`REMAINING_TEMP_COUNT: 0`）。
- 完整回归门 `.\gradlew.bat :importer:test --rerun`：`BUILD SUCCESSFUL in 1m`（278 个目录与 `index.json` 一致、manifest/initial/ES5/内置资源一致性与全部 fixture Rhino 实跑归一化全过）。
- 主仓库与 `jw-adapters/` 未执行 `git commit`/`git push`，原有未提交改动未触碰。

## 未验证风险

- 7 所学校均无本校真实教务账号，未在真实校园网/统一身份认证/真机 WebView 环境实测，全部页面结构、接口返回形状、编码格式与兜底节次时间均依据上游脚本推演（各件 `AUDIT.md` 已逐条列明）。
