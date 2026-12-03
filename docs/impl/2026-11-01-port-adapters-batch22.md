# 批次二十二：再移植十所

上游快照仍是 `03d161a`，没有新提交。内置 147 → 157。适配器库提交 `5a3d743`，CI run `41285887920` 通过，发出 `v2026.11.01.3`。应用本体的版本号没有动。

| 学校 | key | 平台 | 入口 |
|---|---|---|---|
| 泉州职业技术大学 | qvtu | 强智 | `https://jw.qvtu.edu.cn/jsxsd/` |
| 广东科贸职业学院 | gdkm | 强智 | `https://jw.gdkm.edu.cn/jsxsd/` |
| 北京邮电大学 | bupt | 强智，只解析已打开的课表页 | `https://jwgl.bupt.edu.cn/jsxsd/` |
| 仲恺农业工程学院 | zhku | 强智 | `https://edu-admin.zhku.edu.cn/jsxsd/` |
| 闽南科技学院 | mku | 强智新版 layui | `https://jwgl.mku.edu.cn/jsxsd/` |
| 北京师范大学珠海校区 | bnuzh | 青果 | `https://jwxt.bnuzh.edu.cn/` |
| 山西电子科技学院 | sxdzkj | 青果 | `https://jwxt.sxdzkj.edu.cn/` |
| 河南科技学院 | hist | 青果，http | `http://jwgl.hist.edu.cn/cas/login.action` |
| 宁波工程学院 | nbut | 正方，http | `http://jwxt.nbut.edu.cn/jwglxt/xtgl/login_slogin.html` |
| 中国石油大学（北京）克拉玛依校区 | cupk | 树维新版 for-std | `https://eams.cupk.edu.cn/student/for-std/course-table` |

复核后改过的地方：没有学期下拉时仍取当前课表（泉州职业技术大学）。第二学期 2 月开学日用学年的后一年（广东科贸）。全角数字周次和节次先折成半角（北京邮电大学）。已经排了时间的「网络课」不再因课名丢掉（仲恺）。当前页已经是空课表时不再去拉默认学期（闽南科技学院）。7 月按上游默认成当年第一学期（河南科技学院）。带空格或隔着「第」的单双周不再并成每周都上（宁波工程学院、克拉玛依校区）。学期列表带上上游的 `X-Requested-With`，上课时间不先截成 200 字，节次表缺一节只补那一节（北师大珠海）。一门课都认不出时，报错末尾仍保留「请把教务页面的课表截图反馈给空课」。

十所都没有真机验证。河南科技学院和宁波工程学院的教务是 http。
