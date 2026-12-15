package top.jianpushibie.wishplanet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val SpinInk = Color(0xFF2D2536)
private val SpinMuted = Color(0xFF81778A)
private val SpinCard = Color(0xFFFFFEFF)

@Composable
internal fun SpinPage(
    state: OfflineState,
    onClaim: (String) -> Unit,
    onChooseQuestion: (String) -> Unit,
    onFinishTruth: (String) -> Unit,
    onSkipTruth: (String) -> Unit,
    onSetDesignatedQuestion: (Int?) -> Unit,
    onReleaseDeferred: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var selectedQuestion by remember(state.spinRoundState.designatedQuestion) {
        mutableIntStateOf(state.spinRoundState.designatedQuestion ?: -1)
    }

    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("幸运转盘", color = SpinInk, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.headlineMedium)
            Text("每局战绩结算后，都会获得一次免费机会。", color = SpinMuted, style = MaterialTheme.typography.bodySmall)
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = SpinCard),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.fillMaxWidth()
                        .background(
                            Brush.linearGradient(listOf(Color(0xFF805DA0), Color(0xFFC58DAA))),
                            RoundedCornerShape(20.dp)
                        )
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("每局免费抽奖", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                        Text("真心话或 1～10 奖励积分 · 不扣积分 · 不设空奖", color = Color.White, style = MaterialTheme.typography.bodySmall)
                        Text("${state.pendingSpins.size} 次待开启", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpinQuotaTile(
                        title = "今日已发放",
                        value = "${state.spinQuota.todayCredited}/30",
                        remaining = "剩余 ${state.spinQuota.todayRemaining}",
                        modifier = Modifier.weight(1f)
                    )
                    SpinQuotaTile(
                        title = "本周已发放",
                        value = "${state.spinQuota.weekCredited}/150",
                        remaining = "剩余 ${state.spinQuota.weekRemaining}",
                        modifier = Modifier.weight(1f)
                    )
                }
                if (state.spinQuota.deferredPoints > 0) {
                    Text(
                        "待发放奖励积分：${state.spinQuota.deferredPoints} 分。额度恢复后会自动继续发放，已中奖积分不会作废。",
                        color = Color(0xFF8C6433),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = onReleaseDeferred, modifier = Modifier.fillMaxWidth()) {
                        Text("检查并领取待发放积分")
                    }
                }
            }
        }



        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("待处理与最近结果", color = SpinInk, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Text("${state.spins.size} 局", color = SpinMuted, style = MaterialTheme.typography.labelMedium)
        }

        val recent = state.spins.asReversed().take(40)
        if (recent.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = SpinCard), shape = RoundedCornerShape(20.dp)) {
                Column(
                    Modifier.fillMaxWidth().padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text("还没有免费抽奖", color = SpinInk, fontWeight = FontWeight.Bold)
                    Text("完成一局战绩结算后，这里会自动出现免费转盘。", color = SpinMuted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            recent.forEach { spin ->
                SpinRecordCard(
                    record = spin,
                    onClaim = { onClaim(spin.matchId) },
                    onChooseQuestion = { onChooseQuestion(spin.matchId) },
                    onFinishTruth = { onFinishTruth(spin.matchId) },
                    onSkipTruth = { onSkipTruth(spin.matchId) }
                )
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = SpinCard), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("指定下一道题", color = SpinInk, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(
                    state.spinRoundState.designatedQuestion?.let {
                        "已指定：${OfflineSpinEngine.questions[it]}"
                    } ?: "目前为随机选题。指定后，在下一次真心话第二轮转盘中使用一次。",
                    color = SpinMuted,
                    style = MaterialTheme.typography.bodySmall
                )
                Box {
                    OutlinedButton(onClick = { menuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (selectedQuestion in OfflineSpinEngine.questions.indices) {
                                OfflineSpinEngine.questions[selectedQuestion]
                            } else "从原有50道题中选择"
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        modifier = Modifier.heightIn(max = 420.dp)
                    ) {
                        OfflineSpinEngine.questions.forEachIndexed { index, question ->
                            DropdownMenuItem(
                                text = { Text("${index + 1}. ${question}") },
                                onClick = {
                                    selectedQuestion = index
                                    menuExpanded = false
                                }
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = selectedQuestion in OfflineSpinEngine.questions.indices,
                        onClick = { onSetDesignatedQuestion(selectedQuestion) },
                        modifier = Modifier.weight(1f)
                    ) { Text("保存指定题目") }
                    OutlinedButton(
                        enabled = state.spinRoundState.designatedQuestion != null,
                        onClick = {
                            selectedQuestion = -1
                            onSetDesignatedQuestion(null)
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("恢复随机") }
                }
            }
        }
    }
}

@Composable
private fun SpinQuotaTile(
    title: String,
    value: String,
    remaining: String,
    modifier: Modifier = Modifier
) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color(0xFFF7F2FA)), shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = SpinMuted, style = MaterialTheme.typography.labelSmall)
            Text(value, color = SpinInk, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
            Text(remaining, color = SpinMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SpinRecordCard(
    record: SpinRecord,
    onClaim: () -> Unit,
    onChooseQuestion: () -> Unit,
    onFinishTruth: () -> Unit,
    onSkipTruth: () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = SpinCard), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        record.state == SpinStates.PENDING -> "本局免费抽奖"
                        record.kind == SpinKinds.POINTS -> "幸运奖励积分"
                        else -> if (record.asker == SpinAskers.ME) "真心话 · 你问她" else "真心话 · 她问你"
                    },
                    color = SpinInk,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(spinTime(record.createdAt), color = SpinMuted, style = MaterialTheme.typography.labelSmall)
            }

            when {
                record.state == SpinStates.PENDING -> {
                    Text("本局已有一次免费机会，开启后显示转盘结果。", color = SpinMuted, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onClaim, modifier = Modifier.fillMaxWidth()) {
                        Text("开启免费转盘")
                    }
                }
                record.kind == SpinKinds.POINTS -> {
                    Text("+${record.points} 奖励积分", color = Color(0xFF347A61), fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.headlineSmall)
                    Text("已发放 ${record.credited} 分 · 待发放 ${record.remainingPoints} 分", color = SpinMuted, style = MaterialTheme.typography.bodySmall)
                    if (record.remainingPoints > 0) {
                        Text("剩余奖励已保存，不会作废。", color = Color(0xFF8C6433), style = MaterialTheme.typography.bodySmall)
                    }
                }
                else -> {
                    Text(
                        if (record.asker == SpinAskers.ME) "本次由你提问" else "本次由她提问",
                        color = Color(0xFF805DA0),
                        fontWeight = FontWeight.SemiBold
                    )
                    if (record.questionIndex == null) {
                        if (record.state == SpinStates.REVEALED) {
                            Text("第二轮转盘将从原有50道题中选出一道。", color = SpinMuted, style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        Text(
                            OfflineSpinEngine.themeNames[OfflineSpinEngine.themeIndex(record.questionIndex)],
                            color = SpinMuted,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            OfflineSpinEngine.questions[record.questionIndex],
                            color = SpinInk,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    if (record.state == SpinStates.REVEALED) {
                        OutlinedButton(onClick = onChooseQuestion, modifier = Modifier.fillMaxWidth()) {
                            Text(if (record.questionIndex == null) "开启第二轮题目转盘" else "重新抽一道")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onFinishTruth, modifier = Modifier.weight(1f)) {
                                Text("结束本次互动")
                            }
                            OutlinedButton(onClick = onSkipTruth, modifier = Modifier.weight(1f)) {
                                Text("免费跳过")
                            }
                        }
                    } else {
                        Text(
                            if (record.skipped) "本次真心话已免费跳过，不扣积分。" else "本次互动已结束",
                            color = SpinMuted,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
            Text("对局编号：" + record.matchId.takeLast(12), color = SpinMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun spinTime(timestamp: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).apply {
        timeZone = TimeZone.getTimeZone(MatchScoreCalculator.ZONE_ID)
    }.format(Date(timestamp))
