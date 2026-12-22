package com.nullclass.importer.jw.ocr

/**
 * 课表单元格文本解析（纯函数，OCR 与文本适配器共用）。
 *
 * 教务课表里的周次写法五花八门：`1-16周`、`1-16周(单)`、`1,3,5-8周`、`第1-16周`、
 * `2-16双周`、`单周`……这里只做**保守**解析：拿不准就返回 null，让上层要求用户校对，
 * 而不是猜一个看起来合理的范围（错行错列的静默错误比报错更糟）。
 */
object JwCourseTextParser {

    private val WEEK_RANGE = Regex("(\\d{1,2})\\s*[-—~至]\\s*(\\d{1,2})\\s*周?")
    private val WEEK_SINGLE = Regex("(\\d{1,2})\\s*周")

    /** 周次表达式允许的字符：数字、列表分隔符、范围连接符、「第」、单双周标记。 */
    private val WEEK_EXPR_CHAR = Regex("[0-9,，、\\-—~至第单双]")

    private val WEEK_ITEM = Regex("^(\\d{1,2})(?:\\s*[-—~至]\\s*(\\d{1,2}))?$")

    /** 括号里的单双标记：「(单)」「[双周]」。「(单双周)」两个都写等于每周，不在此列。 */
    private const val BRACKETED = "[(（\\[【{]\\s*([单双])\\s*周?\\s*(?:上课)?\\s*[)）\\]】}]"

    /** 后面紧接着另一个周次表达式（数字带「周」）；只跟节次数字的不算。 */
    private const val NOT_NEXT_EXPR = "(?!\\s*第?\\s*\\d[0-9,，、\\-—~至\\s]*周)"

    /**
     * 紧跟在「周」（或它的右括号）后面的单双标记。裸写的「单/双」后面不能再接文字（「单片机室」「双创楼」不是标记）；
     * 逗号、斜杠等分隔符后只认「单周/双周」或带括号的标记，后接周次的属于下一段。
     */
    private val MARK_AFTER_WEEK = Regex(
        "^\\s*(?:[|｜)）\\]】}]\\s*)?(?:$BRACKETED|([单双])(?:周$NOT_NEXT_EXPR|(?!\\p{L})))" +
            "|^\\s*(?:[)）\\]】}]\\s*)?[,，、/／;；]\\s*(?:$BRACKETED|([单双])周)$NOT_NEXT_EXPR",
    )

    /** 写在周次表达式前面的单双标记：「(单)1-8周」「单周 1-16周」。 */
    private val MARK_BEFORE_EXPR = Regex("(?:$BRACKETED|([单双])周)\\s*$")

    /** 范围与「周」之间的括号标记：「1-16(单周)」「1-16(单)周」，归一成「1-16单周」。 */
    private val MARK_AFTER_RANGE = Regex("([-—~至]\\s*\\d{1,2})\\s*$BRACKETED\\s*周?")

    /** 「周」字不在周次后面的老写法里认标记：同样不认嵌在词里的「单」「双」。 */
    private val LOOSE_MARK = Regex("$BRACKETED|([单双])周|(?<!\\p{L})([单双])(?!\\p{L})")

    private val PERIOD_IN_LINE = Regex("(\\d{1,2})\\s*[-—~至]\\s*(\\d{1,2})\\s*节|(\\d{1,2})\\s*节")

    private val COURSE_CODE_PREFIX = Regex("^\\d{4,10}\\s+")
    private val CLASS_SUFFIX = Regex("\\[[0-9A-Za-z]{1,12}]$")
    private val PERIOD_RANGE = Regex("(\\d{1,2})\\s*[-—~至]\\s*(\\d{1,2})")
    private val PERIOD_SINGLE = Regex("(\\d{1,2})")
    private val PERIOD_LABEL = Regex("^(\\d{1,2})\\s*(?:[-—~至]\\s*(\\d{1,2}))?$")

    /** 周次解析结果。 */
    data class WeekSpec(val startWeek: Int, val endWeek: Int, val weekType: String)

    /** "1-16周(单)" / "第2-16周" / "3周" → WeekSpec（取第一个周次段）；解析不出返回 null。 */
    fun parseWeeks(raw: String?, totalWeeks: Int = 30): WeekSpec? =
        parseWeekSpecs(raw, totalWeeks).firstOrNull()

    /**
     * 一段文本里的**全部**周次段。
     *
     * 教务格子常把几个不连续的周次写在同一行（金智：「2-5周,9-17周,星期1,1-2节,汇智楼105」），
     * 只取第一段会静默丢掉后面的周次——课表看着正常，学生却少上了一半的课。
     * 覆盖的写法：「1-16周」「1-16周(单)」「2-16双周」「1,3,5-8周」「第3周」。
     */
    fun parseWeekSpecs(raw: String?, totalWeeks: Int = 30): List<WeekSpec> {
        var text = raw?.trim().orEmpty()
        // 必须出现「周」：否则教室号会被当成周次范围——"教1-101" 里的数字段正好是合法周次的形状
        if (text.isEmpty() || !text.contains('周')) return emptyList()
        text = text.replace("单数周", "单周").replace("双数周", "双周")
        text = MARK_AFTER_RANGE.replace(text) { "${it.groupValues[1]}${it.groupValues[2]}周" }
        val specs = mutableListOf<WeekSpec>()
        var cursor = 0
        // 上一个认出的周次段用到哪里：它的标记不能再被下一段认走
        var consumed = 0
        while (true) {
            val mark = text.indexOf('周', cursor)
            if (mark < 0) break
            // 从「周」往前吃回一整个周次表达式：数字、"1,3," 这样的列表、"5-8" 这样的范围、单双周标记
            var start = mark
            while (start > consumed && WEEK_EXPR_CHAR.matches(text[start - 1].toString())) start--
            val expr = text.substring(start, mark)
            // 标记只认紧贴的：表达式里的优先，其次前置，最后后置
            val prefix = MARK_BEFORE_EXPR.find(text.substring(consumed, start))
                ?.takeIf { expr.firstOrNull()?.let { c -> c.isDigit() || c == '第' } == true }
            val inner = typeOf(expr.filter { it == '单' || it == '双' })
            val suffix = if (inner == null && prefix == null) {
                MARK_AFTER_WEEK.find(text.substring(mark + 1))
            } else {
                null
            }
            val type = inner ?: typeOf(prefix) ?: typeOf(suffix) ?: "ALL"
            var matched = false
            expr.split(',', '，', '、').forEach { item ->
                val bare = item.trim().removePrefix("第").replace("单", "").replace("双", "").trim()
                val match = WEEK_ITEM.matchEntire(bare) ?: return@forEach
                val first = match.groupValues[1].toIntOrNull() ?: return@forEach
                val last = match.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: first
                if (first < 1 || last < first || last > totalWeeks) return@forEach
                specs += WeekSpec(first, last, type)
                matched = true
            }
            cursor = mark + 1 + (suffix?.value?.length ?: 0)
            if (matched) consumed = cursor
        }
        // 表达式不在「周」前面时的老写法兜底（如「周次 1-16」）
        return specs.ifEmpty { legacyWeekSpec(text, totalWeeks)?.let { listOf(it) }.orEmpty() }
    }

    private fun typeOf(marks: String): String? = when {
        marks.isEmpty() -> null
        marks.all { it == '单' } -> "ODD"
        marks.all { it == '双' } -> "EVEN"
        else -> "ALL"
    }

    private fun typeOf(match: MatchResult?): String? =
        match?.let { typeOf(it.groupValues.drop(1).joinToString("")) }

    private fun legacyWeekSpec(text: String, totalWeeks: Int): WeekSpec? {
        val type = typeOf(LOOSE_MARK.find(text)) ?: "ALL"
        WEEK_RANGE.find(text)?.let { match ->
            val start = match.groupValues[1].toIntOrNull() ?: return null
            val end = match.groupValues[2].toIntOrNull() ?: return null
            if (start < 1 || end < start || end > totalWeeks) return null
            return WeekSpec(start, end, type)
        }
        WEEK_SINGLE.find(text)?.let { match ->
            val week = match.groupValues[1].toIntOrNull() ?: return null
            if (week < 1 || week > totalWeeks) return null
            return WeekSpec(week, week, type)
        }
        return null
    }

    /**
     * 从整行里抠显式节次：「2-5周,星期1,1-2节,汇智楼105」→ (1, 2)；没有就返回 null。
     *
     * 为什么要它：格子跨多节时（连堂），行锚点只知道这门课从哪一行**开始**，
     * 拿它当节次会把 1-2 节的课记成 1 节。
     */
    fun parsePeriodsInLine(raw: String?): Pair<Int, Int>? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val match = PERIOD_IN_LINE.find(text) ?: return null
        val first = match.groupValues[1].ifEmpty { match.groupValues[3] }.toIntOrNull() ?: return null
        val last = match.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: first
        if (first < 1 || last < first || last > 30) return null
        return first to last
    }

    /**
     * 从整行里抠教室：「2-5周,星期1,1-2节,汇智楼105」→「汇智楼105」。
     *
     * 教务格子常把「周次/星期/节次/教室」挤在同一行，逐行找整行是教室的写法会整条漏掉。
     */
    fun locationInLine(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (looksLikeLocation(text)) return text
        return text.split(',', '，', '、', ';', '；', ' ', '\n')
            .map { it.trim() }
            .firstOrNull { looksLikeLocation(it) }
    }

    /**
     * 「2010020 C语言程序设计[05]」→「C语言程序设计」：课号前缀与教学班后缀不是课名的一部分。
     *
     * 不去掉的话，同一门课的 A/B 教学班会（"[05]" 与 "[05S01]"）会变成两门课，
     * 而且课表上显示的是"2010020 C语言程序设计[05]"这种没人这么叫的名字。
     */
    fun cleanCourseName(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return text
        var cleaned = text.replace(COURSE_CODE_PREFIX, "").trim()
        while (true) {
            val next = cleaned.replace(CLASS_SUFFIX, "").trim()
            if (next == cleaned) break
            cleaned = next
        }
        return cleaned.ifEmpty { text }
    }

    /** "1-2" / "3" → (start, end)；解析不出返回 null。 */
    fun parsePeriods(raw: String?): Pair<Int, Int>? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        PERIOD_RANGE.find(text)?.let { match ->
            val start = match.groupValues[1].toIntOrNull() ?: return null
            val end = match.groupValues[2].toIntOrNull() ?: return null
            if (start < 1 || end < start || end > 30) return null
            return start to end
        }
        PERIOD_SINGLE.find(text)?.let { match ->
            val value = match.groupValues[1].toIntOrNull() ?: return null
            if (value < 1 || value > 30) return null
            return value to value
        }
        return null
    }

    /**
     * 节次**列**里的纯节次标注："3" / "3-4" / "第3-4节"。
     * 与 [parsePeriods] 的区别：这里要求整段文本就是节次标注（`1-16周` 不算），
     * 因为节次列是行锚点的唯一来源，认错一行会让整行课程静默错位。
     *
     * 单元格里若混了别的行（常见写法是「节次」与「上课时间」叠在一格，"3\n10:00-10:45"，
     * 多行文本用换行拼接），逐行找第一行纯节次标注——不这么做的话整张表都找不到行锚点。
     * "08:00" 这类时间不会命中（正则不接受冒号）。
     */
    fun parsePeriodLabel(raw: String?): IntRange? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        parsePeriodLabelLine(text)?.let { return it }
        if (!text.contains('\n')) return null
        return text.lineSequence()
            .map { it.trim() }
            .firstNotNullOfOrNull { line -> parsePeriodLabelLine(line) }
    }

    private fun parsePeriodLabelLine(raw: String): IntRange? {
        val text = raw.trim().removePrefix("第").removeSuffix("节").trim()
        if (text.isEmpty()) return null
        val match = PERIOD_LABEL.matchEntire(text) ?: return null
        val start = match.groupValues[1].toIntOrNull() ?: return null
        val end = match.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: start
        if (start < 1 || end < start || end > 30) return null
        return start..end
    }

    private val TIME_LABEL = Regex("^\\d{1,2}[:：]\\d{2}(\\s*[-—~至]\\s*\\d{1,2}[:：]\\d{2})?$")

    /**
     * 上课时间标注：「08:00」「08：00」「08:00-08:45」。
     *
     * 只用来在**节次号一个都认不出时**定行；它本身不是节次（有冒号，跟「1-2」不会混），
     * 由行序推断出来的节次号要在校对页上讲清楚。
     */
    fun looksLikeTimeLabel(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return false
        if (TIME_LABEL.matches(text)) return true
        if (!text.contains('\n')) return false
        return text.lineSequence().map { it.trim() }.any { TIME_LABEL.matches(it) }
    }

    private val DAY_LABELS = listOf(
        "周一" to 1, "星期一" to 1, "礼拜一" to 1, "monday" to 1, "mon" to 1,
        "周二" to 2, "星期二" to 2, "礼拜二" to 2, "tuesday" to 2, "tues" to 2, "tue" to 2,
        "周三" to 3, "星期三" to 3, "礼拜三" to 3, "wednesday" to 3, "wed" to 3,
        "周四" to 4, "星期四" to 4, "礼拜四" to 4, "thursday" to 4, "thurs" to 4, "thur" to 4, "thu" to 4,
        "周五" to 5, "星期五" to 5, "礼拜五" to 5, "friday" to 5, "fri" to 5,
        "周六" to 6, "星期六" to 6, "礼拜六" to 6, "saturday" to 6, "sat" to 6,
        "周日" to 7, "周天" to 7, "星期日" to 7, "星期天" to 7, "sunday" to 7, "sun" to 7,
    )

    /** 英文缩写按整词认：课名里的 "Money"、"Satellite" 不是星期。 */
    private val DAY_PATTERNS = DAY_LABELS.map { (label, day) ->
        val word = label.first() in 'a'..'z'
        Regex(if (word) "(?<![a-z])$label(?![a-z])" else label) to day
    }

    /** "周一" / "星期一" / "MON" → 1..7；认不出返回 null。 */
    fun parseDayOfWeek(raw: String?): Int? {
        val text = raw?.trim()?.lowercase().orEmpty()
        if (text.isEmpty()) return null
        DAY_PATTERNS.firstOrNull { it.first.containsMatchIn(text) }?.let { return it.second }
        return null
    }

    /** 整行里的星期标注：「2-5周,星期1,1-2节,汇智楼105」→ 1。 */
    // 「周」后面的阿拉伯数字多半是节次或下一段周次（"1-16周 3-4节"），只有「星期/礼拜」后的数字才算
    private val DAY_IN_LINE = Regex("(?:星期|礼拜)\\s*([一二三四五六日天1-7])|周\\s*([一二三四五六日天])")

    /**
     * 从整行文本里抠星期。
     *
     * 为什么要它：格子里的星期比「它落在哪一列」可靠——一格横跨好几个星期列（合班课常见）、
     * 表头排得偏一点，列都会指错日子，而教务页面写在格子里的「星期N」是它自己说的。
     * 认不出返回 null，由上层退回按列判。
     */
    fun parseDayInLine(raw: String?): Int? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        parseDayOfWeek(text)?.let { return it }
        val token = DAY_IN_LINE.find(text)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() } ?: return null
        return when (token) {
            "一" -> 1
            "二" -> 2
            "三" -> 3
            "四" -> 4
            "五" -> 5
            "六" -> 6
            "日", "天" -> 7
            else -> token.toIntOrNull()?.takeIf { it in 1..7 }
        }
    }

    /**
     * 课表里常见的教室写法：教学楼、实验楼、A101、1-101 等。
     *
     * 字母＋数字那条要卡在词首：教学班号 "[05S01]" 里的 "S01" 否则会命中，
     * 「6120011 职业生涯与发展规划[03S01]」这种课名行就会被当成教室。
     */
    private val LOCATION_HINT = Regex(
        "(楼|馆|室|教室|机房|中心|操场|体育馆|报告厅|校区" +
            "|(?<![0-9A-Za-z])[A-Za-z]\\s?\\d{2,4}" +
            "|(?<!\\d)\\d{1,2}\\s?[-—]\\s?\\d{3,4})",
    )

    fun looksLikeLocation(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        // 含「周」的是周次文本，别把 "1-16周" 当成教室 "1-101"
        if (text.isEmpty() || text.contains('周')) return false
        return LOCATION_HINT.containsMatchIn(text)
    }

    private val TEACHER_HINT = Regex("^[\\u4e00-\\u9fa5]{2,4}([,，、/][\\u4e00-\\u9fa5]{2,4})*$")

    fun looksLikeTeacher(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        return text.isNotEmpty() && TEACHER_HINT.matches(text)
    }
}
