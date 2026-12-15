package top.jianpushibie.wishplanet

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.TimeZone

private val MatchInk = Color(0xFF2D2536)
private val MatchMuted = Color(0xFF81778A)
private val MatchCard = Color(0xFFFFFEFF)

@Composable
internal fun MatchPage(
    state: OfflineState,
    onAddMatch: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("战绩结算", fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, color = MatchInk)
            Text("手动填写本局数据，系统按规则计算并保存积分。", color = MatchMuted, style = MaterialTheme.typography.bodySmall)
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = MatchCard),
            shape = RoundedCornerShape(22.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("当前战绩积分", color = MatchMuted, style = MaterialTheme.typography.labelLarge)
                Text(state.battlePoints.toString() + " 分", color = MatchInk, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                Text("当前连胜：" + state.matchQuota.currentStreak + " / 10", color = MatchInk, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MatchQuotaCard(
                title = "今日额度",
                used = state.matchQuota.todayEarned,
                remaining = state.matchQuota.todayRemaining,
                maximum = MatchScoreCalculator.DAILY_CAP,
                modifier = Modifier.weight(1f)
            )
            MatchQuotaCard(
                title = "本周额度",
                used = state.matchQuota.weekEarned,
                remaining = state.matchQuota.weekRemaining,
                maximum = MatchScoreCalculator.WEEKLY_CAP,
                modifier = Modifier.weight(1f)
            )
        }
        Button(onClick = onAddMatch, modifier = Modifier.fillMaxWidth()) {
            Text("＋ 录入本局战绩")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("最近战绩", modifier = Modifier.weight(1f), color = MatchInk, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
            Text(state.matches.size.toString() + " 局", color = MatchMuted, style = MaterialTheme.typography.labelMedium)
        }
        if (state.matches.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = MatchCard), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("还没有战绩记录", color = MatchInk, fontWeight = FontWeight.Bold)
                    Text("点击“录入本局战绩”，手动填写淘汰、名次和其他加分项目。", color = MatchMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            state.matches.asReversed().take(30).forEach { record ->
                MatchRecordCard(record)
            }
        }
    }
}

@Composable
private fun MatchQuotaCard(
    title: String,
    used: Int,
    remaining: Int,
    maximum: Int,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MatchCard),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = MatchMuted, style = MaterialTheme.typography.labelMedium)
            Text(remaining.toString() + " 分", color = MatchInk, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            Text("已用 " + used + " / " + maximum, color = MatchMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun MatchRecordCard(record: MatchRecord) {
    val score = record.breakdown
    Card(
        colors = CardDefaults.cardColors(containerColor = MatchCard),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("第" + record.input.rank + "名 · 淘汰" + record.input.kills, modifier = Modifier.weight(1f), color = MatchInk, fontWeight = FontWeight.Bold)
                Text("+" + record.earned + "分", color = Color(0xFF347A61), fontWeight = FontWeight.ExtraBold)
            }
            Text(
                "原始 " + record.rawScore + " 分 · 连胜 +" + score.streakBonus +
                    " · " + matchTime(record.createdAt),
                color = MatchMuted,
                style = MaterialTheme.typography.bodySmall
            )
            if (record.quotaLimited) {
                Text("额度限制：本局实际入账少于原始得分", color = Color(0xFF9A6B32), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
internal fun MatchEntryDialog(
    state: OfflineState,
    onDismiss: () -> Unit,
    onSettle: (MatchInput) -> Unit
) {
    val matchId = remember { UUID.randomUUID().toString() }
    var killsText by rememberSaveable { mutableStateOf("") }
    var rankText by rememberSaveable { mutableStateOf("") }
    var grenadeText by rememberSaveable { mutableStateOf("0") }
    var squadWipesText by rememberSaveable { mutableStateOf("0") }
    var rescues by rememberSaveable { mutableIntStateOf(0) }
    var revenge by rememberSaveable { mutableIntStateOf(0) }
    var taskPoints by rememberSaveable { mutableIntStateOf(0) }
    var teamwork by rememberSaveable { mutableStateOf(false) }
    var teammateAlive by rememberSaveable { mutableStateOf(false) }
    var teammateZeroKillsAlive by rememberSaveable { mutableStateOf(false) }

    val input = MatchInput(
        matchId = matchId,
        kills = killsText.toIntOrNull() ?: -1,
        rank = rankText.toIntOrNull() ?: -1,
        grenadeKills = grenadeText.toIntOrNull() ?: -1,
        squadWipes = squadWipesText.toIntOrNull() ?: -1,
        rescues = rescues,
        revenge = revenge,
        taskPoints = taskPoints,
        teamwork = teamwork,
        teammateAlive = teammateAlive,
        teammateZeroKillsAlive = teammateZeroKillsAlive
    )
    val preview = runCatching { MatchScoreCalculator.calculate(input, state.matchQuota.currentStreak) }
    val breakdown = preview.getOrNull()
    val expectedEarned = breakdown?.let {
        minOf(
            it.rawScore,
            MatchScoreCalculator.PER_MATCH_CAP,
            state.matchQuota.todayRemaining,
            state.matchQuota.weekRemaining,
            (Int.MAX_VALUE - state.points).coerceAtLeast(0)
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动录入战绩") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 590.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MatchNumberField(
                        value = killsText,
                        onValueChange = { killsText = it.filter(Char::isDigit).take(3) },
                        label = "有效淘汰数",
                        modifier = Modifier.weight(1f)
                    )
                    MatchNumberField(
                        value = rankText,
                        onValueChange = {
                            rankText = it.filter(Char::isDigit).take(3)
                            if (rankText.toIntOrNull() != 1) {
                                teammateAlive = false
                                teammateZeroKillsAlive = false
                            }
                        },
                        label = "最终名次",
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("名次快捷选择", color = MatchMuted, style = MaterialTheme.typography.labelMedium)
                MatchChoiceChips(
                    values = listOf(1, 2, 3, 5, 10, 11),
                    selected = rankText.toIntOrNull(),
                    label = { if (it == 11) "11名及以后" else "第" + it + "名" },
                    onSelect = { rankText = it.toString() }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MatchNumberField(
                        value = grenadeText,
                        onValueChange = { grenadeText = it.filter(Char::isDigit).take(3) },
                        label = "手雷淘汰数",
                        modifier = Modifier.weight(1f)
                    )
                    MatchNumberField(
                        value = squadWipesText,
                        onValueChange = { squadWipesText = it.filter(Char::isDigit).take(2) },
                        label = "单灭满编队数",
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("手雷淘汰与满编队所含4次淘汰不能重复计算。", color = MatchMuted, style = MaterialTheme.typography.labelSmall)
                MatchChoiceSection(
                    title = "有效救援（最多2次）",
                    values = listOf(0, 1, 2),
                    selected = rescues,
                    label = { it.toString() + "次" },
                    onSelect = { rescues = it }
                )
                MatchChoiceSection(
                    title = "复仇（最多2次）",
                    values = listOf(0, 1, 2),
                    selected = revenge,
                    label = { it.toString() + "次" },
                    onSelect = { revenge = it }
                )
                MatchChoiceSection(
                    title = "指定任务奖励",
                    values = listOf(0, 2, 3, 4, 5),
                    selected = taskPoints,
                    label = { if (it == 0) "无" else "+" + it + "分" },
                    onSelect = { taskPoints = it }
                )
                MatchSwitchRow("最佳配合（+2分）", teamwork, { teamwork = it })
                MatchSwitchRow(
                    "队友存活吃鸡（+2分）",
                    teammateAlive,
                    {
                        teammateAlive = it
                        if (!it) teammateZeroKillsAlive = false
                    },
                    enabled = rankText.toIntOrNull() == 1
                )
                MatchSwitchRow(
                    "队友零淘汰且存活吃鸡（额外+2分）",
                    teammateZeroKillsAlive,
                    { teammateZeroKillsAlive = it },
                    enabled = teammateAlive
                )
                Divider(color = Color(0xFFEAE4EF))
                Text("实时积分预览", color = MatchInk, fontWeight = FontWeight.Bold)
                Text("请按实际战绩填写名次；确认结算后记录不可直接修改。", color = MatchMuted, style = MaterialTheme.typography.labelSmall)
                if (breakdown != null) {
                    Text(
                        "淘汰 +" + breakdown.killsPoints +
                            " · 名次 +" + breakdown.rankBonus +
                            " · 淘汰里程碑 +" + breakdown.killMilestoneBonus,
                        color = MatchInk,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "手雷 +" + breakdown.grenadeBonus +
                            " · 满编队 +" + breakdown.squadWipeBonus +
                            " · 救援 +" + breakdown.rescueBonus +
                            " · 复仇 +" + breakdown.revengeBonus,
                        color = MatchInk,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "任务 +" + breakdown.taskBonus +
                            " · 配合 +" + breakdown.teamworkBonus +
                            " · 队友 +" + (breakdown.teammateAliveBonus + breakdown.teammateZeroKillsBonus) +
                            " · 连胜 +" + breakdown.streakBonus,
                        color = MatchInk,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "原始得分 " + breakdown.rawScore + " 分 · 预计入账 +" + expectedEarned + " 分",
                        color = Color(0xFF347A61),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "本局最多30 · 今日剩余" + state.matchQuota.todayRemaining +
                            " · 本周剩余" + state.matchQuota.weekRemaining,
                        color = MatchMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                } else {
                    Text(preview.exceptionOrNull()?.message ?: "请检查填写内容", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = breakdown != null,
                onClick = { onSettle(input) }
            ) { Text("确认结算并保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun MatchNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier
    )
}

@Composable
private fun MatchChoiceSection(
    title: String,
    values: List<Int>,
    selected: Int,
    label: (Int) -> String,
    onSelect: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = MatchInk, style = MaterialTheme.typography.labelLarge)
        MatchChoiceChips(values, selected, label, onSelect)
    }
}

@Composable
private fun MatchChoiceChips(
    values: List<Int>,
    selected: Int?,
    label: (Int) -> String,
    onSelect: (Int) -> Unit
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        values.forEach { value ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label(value), style = MaterialTheme.typography.labelSmall) }
            )
        }
    }
}

@Composable
private fun MatchSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), color = if (enabled) MatchInk else MatchMuted, style = MaterialTheme.typography.bodySmall)
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
internal fun MatchResultDialog(
    record: MatchRecord,
    onDismiss: () -> Unit
) {
    val score = record.breakdown
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("战绩结算完成") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("本局实际入账 +" + record.earned + " 战绩积分", color = Color(0xFF347A61), fontWeight = FontWeight.Bold)
                Text("原始得分：" + record.rawScore + " 分")
                Text("名次奖励 +" + score.rankBonus + " · 淘汰里程碑 +" + score.killMilestoneBonus)
                Text("手雷 +" + score.grenadeBonus + " · 满编队 +" + score.squadWipeBonus)
                Text("救援 +" + score.rescueBonus + " · 复仇 +" + score.revengeBonus)
                Text("任务 +" + score.taskBonus + " · 配合 +" + score.teamworkBonus)
                Text("队友 +" + (score.teammateAliveBonus + score.teammateZeroKillsBonus) + " · 连胜 +" + score.streakBonus)
                if (record.quotaLimited) {
                    Text("本局受到积分额度限制，未入账部分不计入积分。", color = Color(0xFF9A6B32), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("完成") }
        }
    )
}

private fun matchTime(timestamp: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).apply {
        timeZone = TimeZone.getTimeZone(MatchScoreCalculator.ZONE_ID)
    }.format(Date(timestamp))
