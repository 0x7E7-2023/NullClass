package com.nullclass.feature.edit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nullclass.core.model.ScheduleBlock
import com.nullclass.core.model.SectionMath
import com.nullclass.core.model.WeekType
import com.nullclass.core.ui.i18n.dayOfWeekShortLabel
import com.nullclass.core.ui.i18n.periodRangeLabel
import com.nullclass.core.ui.theme.CoursePalette

/** 星期选择格：外观同 FilterChip（选中填色、未选描边），宽度由调用方按比例分配。 */
@Composable
private fun DayToggle(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.height(32.dp),
        shape = MaterialTheme.shapes.small,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge, fontSize = 12.sp, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * 单条时间安排编辑卡：周次范围、单双周、星期、节次（小节/大节双模式）、教室。
 */
@Composable
fun BlockEditor(
    block: EditableBlock,
    totalWeeks: Int,
    totalPeriods: Int,
    onUpdate: (EditableBlock) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.edit_block_section),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.edit_block_remove),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }

            // 周次范围
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberStepper(
                    label = stringResource(R.string.edit_block_week_prefix),
                    value = block.startWeek,
                    range = startRange(block.endWeek, totalWeeks),
                    onChange = { onUpdate(block.copy(startWeek = it)) },
                )
                Text(
                    stringResource(R.string.edit_block_range_separator),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NumberStepper(
                    label = "",
                    value = block.endWeek,
                    range = endRange(block.startWeek, totalWeeks),
                    onChange = { onUpdate(block.copy(startWeek = minOf(block.startWeek, it), endWeek = it)) },
                )
                Text(
                    stringResource(R.string.edit_block_week_suffix),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 单双周
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val options = listOf(
                    WeekType.ALL to stringResource(R.string.edit_block_week_type_all),
                    WeekType.ODD to stringResource(R.string.edit_block_week_type_odd),
                    WeekType.EVEN to stringResource(R.string.edit_block_week_type_even),
                )
                options.forEachIndexed { index, (type, label) ->
                    SegmentedButton(
                        selected = block.weekType == type,
                        onClick = { onUpdate(block.copy(weekType = type)) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    ) { Text(label, fontSize = 12.sp) }
                }
            }

            // 星期
            // 七个等宽：星期缩写各语言长短不一（中文一个字、英文两个字母）。FilterChip 自带约 32dp
            // 内边距，一行七个时留给文字的只剩十来 dp，两个字母就会被截断，所以用 Surface 自己画
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                for (day in 1..7) {
                    DayToggle(
                        label = dayOfWeekShortLabel(day),
                        selected = block.dayOfWeek == day,
                        onClick = { onUpdate(block.copy(dayOfWeek = day)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 节次：小节 / 大节双模式
            PeriodPicker(
                block = block,
                totalPeriods = totalPeriods,
                onUpdate = onUpdate,
            )

            OutlinedTextField(
                value = block.location,
                onValueChange = { onUpdate(block.copy(location = it)) },
                label = { Text(stringResource(R.string.edit_block_location)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** 节次选择：按小节（起-止）/ 按大节（大节 N ⇄ 2N-1..2N）即时互转。 */
@Composable
private fun PeriodPicker(
    block: EditableBlock,
    totalPeriods: Int,
    onUpdate: (EditableBlock) -> Unit,
) {
    var sectionMode by remember(block.id) { mutableStateOf(false) }
    val sectionCount = SectionMath.sectionCount(totalPeriods)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.edit_block_period),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilterChip(
                selected = !sectionMode,
                onClick = { sectionMode = false },
                label = { Text(stringResource(R.string.edit_block_period_by_period), fontSize = 12.sp) },
            )
            FilterChip(
                selected = sectionMode,
                onClick = { sectionMode = true },
                label = { Text(stringResource(R.string.edit_block_period_by_section), fontSize = 12.sp) },
            )
        }

        if (sectionMode) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                (1..sectionCount).forEach { section ->
                    val range = SectionMath.sectionPeriodRange(section)
                    val end = range.last.coerceAtMost(totalPeriods)
                    val selected = block.startPeriod == range.first && block.endPeriod == end
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdate(block.copy(startPeriod = range.first, endPeriod = end)) },
                        label = {
                            Text(stringResource(R.string.edit_block_section_chip, section), fontSize = 12.sp)
                        },
                    )
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberStepper(
                    label = stringResource(R.string.edit_block_period_prefix),
                    value = block.startPeriod,
                    range = startRange(block.endPeriod, totalPeriods),
                    onChange = { onUpdate(block.copy(startPeriod = it)) },
                )
                Text(
                    stringResource(R.string.edit_block_range_separator),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NumberStepper(
                    label = "",
                    value = block.endPeriod,
                    range = endRange(block.startPeriod, totalPeriods),
                    onChange = { onUpdate(block.copy(startPeriod = minOf(block.startPeriod, it), endPeriod = it)) },
                )
                Text(
                    stringResource(R.string.edit_block_period_suffix),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text(
            text = periodRangeLabel(
                ScheduleBlock(
                    startWeek = 1,
                    endWeek = 1,
                    dayOfWeek = 1,
                    startPeriod = block.startPeriod,
                    endPeriod = block.endPeriod,
                ),
            ),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// 学期周数或节次数缩小后，旧课块会整段落在上限之外：两端都按上限收口，否则区间颠倒
/** 起点（周/节）可选范围。 */
internal fun startRange(end: Int, total: Int): IntRange = 1..minOf(end, total)

/** 终点可选范围；起点本身越界时下界退到上限，调终点时起点一起收回。 */
internal fun endRange(start: Int, total: Int): IntRange = minOf(start, total)..total

/** 紧凑数字步进器：[−] 值 [+]，范围外禁用（核心图标集无 Remove，用文本符号）。 */
@Composable
internal fun NumberStepper(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (label.isNotEmpty()) {
            Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val decreaseLabel = stringResource(R.string.edit_stepper_decrease)
        Text(
            text = "−",
            fontSize = 18.sp,
            color = if (value > range.first) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
            modifier = Modifier
                .size(28.dp)
                // 「−」是画出来的符号，读屏会念成「减号」；与右边「+」按钮一样给出动作名
                .semantics { contentDescription = decreaseLabel }
                .clickable(enabled = value > range.first) { onChange((value - 1).coerceIn(range.first, range.last)) }
                .wrapContentSize(Alignment.Center),
        )
        Text(
            value.toString(),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        IconButton(
            onClick = { onChange((value + 1).coerceIn(range.first, range.last)) },
            enabled = value < range.last,
            modifier = Modifier.size(28.dp),
        ) {
            Icon(
                Icons.Default.Add,
                contentDescription = stringResource(R.string.edit_stepper_increase),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** 12 色选择器。 */
@Composable
internal fun ColorPalettePicker(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    // 一行放不下 12 个色块（手机竖屏约 428dp 对 328dp），换行显示
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        CoursePalette.forEachIndexed { index, color ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .size(if (selected) 32.dp else 28.dp)
                    .border(
                        width = if (selected) 3.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                        shape = CircleShape,
                    )
                    .padding(if (selected) 5.dp else 4.dp)
                    .background(color, CircleShape)
                    .clickable { onSelect(index) },
            )
        }
    }
}
