# 批次二十三：再移植十所

上游快照仍是 `03d161a`，没有新提交。内置 157 → 167。适配器库提交 `c86b5ad`，CI run `41290033823` 通过，发出 `v2026.11.01.4`。应用本体的版本号没有动。

| 学校 | key | 平台 | 入口 |
|---|---|---|---|
| 中国石油大学（北京） | cup | 树维 for-std | `https://bk.cup.edu.cn/student/for-std/course-table` |
| 南华大学 | usc | 强智，http，端口 8924 | `http://jwzx.usc.edu.cn:8924/jsxsd/` |
| 河北东方学院 | hbdfxy | 强智，http，IP | `http://219.148.95.56:10000/jsxsd/` |
| 河北地质大学华信学院 | hbguhx | 强智，http，IP | `http://61.182.88.214:8090/jsxsd/` |
| 广东轻工职业技术大学 | gdipu | 强智，按周取门户课表 | `https://jw.gdipu.edu.cn/jsxsd/` |
| 四川工商职业技术学院 | sctbc | 正方，网站根，http | `http://jw.sctbc.edu.cn/xtgl/login_slogin.html` |
| 茂名职业技术学院 | mmpt | 正方，网站根 | `https://jwc.mmpt.edu.cn/xtgl/login_slogin.html` |
| 广东工业大学 | gdut | URP | `https://jxfw.gdut.edu.cn/` |
| 成都中医药大学 | cdutcm | 乘方 / URP | `https://jwweb.cdutcm.edu.cn/xsgrkbcx!xsgrkbMain.action` |
| 暨南大学 | jnu | 金智 jwapp | `https://jw.jnu.edu.cn/jwapp/sys/wdkb/*default/index.do` |

复核后改过的地方：节次表缺号时只补缺的那几节，避免课表格子把更高的节次裁掉（中国石油大学（北京））。第 1 周没有日期时按周号倒推开学日；周号写成「第N周」或「N周」也算总周数（南华大学）。没有上课时间的节次行不再把整张时间表换成常用 12 节；「第1-第2节」能读成第 1 到 2 节（四川工商职业技术学院）。同一格里两段「周次+节次」拆开，不并成一段（河北地质大学华信学院）。认不出的单双原文先截到 20 字，提醒末尾不会被截掉（南华大学、河北东方学院）。有周历时空周跳过后继续要后面的周；行首空白的节次格不把星期一挤掉（广东轻工职业技术大学）。

十所都没有真机验证。南华大学、河北东方学院、河北地质大学华信学院、四川工商职业技术学院的教务是 http。
