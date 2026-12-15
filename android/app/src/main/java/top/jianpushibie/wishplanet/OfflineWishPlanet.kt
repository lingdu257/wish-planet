package top.jianpushibie.wishplanet

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private val Ink = Color(0xFF2D2536)
private val Muted = Color(0xFF81778A)
private val CardWhite = Color(0xFFFFFEFF)

@Composable
internal fun OfflineWishPlanet(store: OfflineStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var state by remember { mutableStateOf(store.load()) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var showEditor by remember { mutableStateOf(false) }
    var editingWheel by remember { mutableStateOf<WheelDefinition?>(null) }
    var deletingWheel by remember { mutableStateOf<WheelDefinition?>(null) }
    var showAdjust by remember { mutableStateOf(false) }
    var adjustPositive by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<WheelOutcome?>(null) }
    var showMatchEntry by remember { mutableStateOf(false) }
    var matchResult by remember { mutableStateOf<MatchRecord?>(null) }

    fun message(value: String) {
        scope.launch { snackbar.showSnackbar(value) }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val saved = runCatching {
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error("无法创建备份文件")
                output.use { it.write(store.exportBackup().toByteArray(Charsets.UTF_8)) }
            }
            message(if (saved.isSuccess) "本地备份已导出" else "导出失败：" + (saved.exceptionOrNull()?.message ?: "未知错误"))
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val restored = runCatching {
                val input = context.contentResolver.openInputStream(uri) ?: error("无法读取备份文件")
                input.bufferedReader(Charsets.UTF_8).use { store.importBackup(it.readText()) }
            }
            restored.onSuccess {
                state = it
                message("备份恢复成功，积分、转盘和战绩记录已载入")
            }.onFailure {
                message("恢复失败：" + (it.message ?: "备份文件无效"))
            }
        }
    }

    fun claimFreeSpin(matchId: String) {
        runCatching { store.claimSpin(matchId) }
            .onSuccess { pair ->
                state = pair.first
                val spin = pair.second
                val isTruth = spin.kind == SpinKinds.TRUTH
                val labels = if (isTruth) listOf("真心话", "奖励积分") else OfflineSpinEngine.pointValues.map { "+$it 分" }
                val index = if (isTruth) 0 else (spin.points - 1).coerceIn(0, 9)
                val selected = if (isTruth) "真心话" else "+${spin.points} 奖励积分"
                val detail = if (isTruth) {
                    "本次提问方向：" + if (spin.asker == SpinAskers.ME) "你问她。" else "她问你。"
                } else {
                    "已发放 ${spin.credited} 分，待发放 ${spin.remainingPoints} 分。"
                }
                result = WheelOutcome("每局免费幸运转盘", labels, index, selected, detail)
            }
            .onFailure { message(it.message ?: "免费抽奖开启失败") }
    }

    fun chooseTruthQuestion(matchId: String) {
        runCatching { store.chooseTruthQuestion(matchId) }
            .onSuccess { pair ->
                state = pair.first
                val spin = pair.second
                val questionIndex = spin.questionIndex ?: error("题目转盘没有结果")
                val question = OfflineSpinEngine.questions[questionIndex]
                val theme = OfflineSpinEngine.themeNames[OfflineSpinEngine.themeIndex(questionIndex)]
                result = WheelOutcome(
                    "真心话第二轮转盘",
                    OfflineSpinEngine.questions,
                    questionIndex,
                    question,
                    "主题：$theme"
                )
            }
            .onFailure { message(it.message ?: "第二轮题目转盘失败") }
    }

    fun finishTruth(matchId: String) {
        runCatching { store.finishTruth(matchId) }
            .onSuccess {
                state = it
                message("本次互动已结束")
            }
            .onFailure { message(it.message ?: "结束互动失败") }
    }

    fun skipTruth(matchId: String) {
        runCatching { store.skipTruth(matchId) }
            .onSuccess {
                state = it
                message("本次真心话已免费跳过，没有扣除积分")
            }
            .onFailure { message(it.message ?: "免费跳过失败") }
    }

    fun setDesignatedQuestion(questionIndex: Int?) {
        runCatching { store.setDesignatedQuestion(questionIndex) }
            .onSuccess {
                state = it
                message(if (questionIndex == null) "已恢复随机选题" else "下一道题已指定")
            }
            .onFailure { message(it.message ?: "指定题目保存失败") }
    }

    fun releaseDeferredPoints() {
        runCatching { store.releaseDeferredSpinPoints() }
            .onSuccess {
                state = it
                message("已检查奖励积分发放额度")
            }
            .onFailure { message(it.message ?: "领取待发放积分失败") }
    }

    fun spin(wheel: WheelDefinition) {
        runCatching { store.spin(wheel.id) }
            .onSuccess { pair ->
                state = pair.first
                val receipt = pair.second
                val walletLabel = WalletAccounts.label(receipt.accountKey)
                val detail = when {
                    receipt.appliedDelta > 0 -> walletLabel + "增加 " + receipt.appliedDelta +
                        " 分；该账户余额 " + receipt.balanceAfter + " 分，总积分 " +
                        receipt.totalBalanceAfter + " 分。"
                    receipt.appliedDelta < 0 -> walletLabel + "扣除 " + -receipt.appliedDelta +
                        " 分；该账户余额 " + receipt.balanceAfter + " 分，总积分 " +
                        receipt.totalBalanceAfter + " 分。"
                    receipt.requestedDelta < 0 -> walletLabel + "余额不足，本次只扣除可用积分。总积分 " +
                        receipt.totalBalanceAfter + " 分。"
                    else -> "本次结果不改变积分，总积分 " + receipt.totalBalanceAfter + " 分。"
                }
                result = WheelOutcome(
                    wheelTitle = receipt.wheelTitle,
                    labels = receipt.labels,
                    index = receipt.index,
                    selectedLabel = receipt.selectedLabel,
                    detail = detail
                )
            }
            .onFailure { message(it.message ?: "转盘启动失败") }
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFFFEFCFF)) {
                NavigationBarItem(
                    selected = page == 0,
                    onClick = { page = 0 },
                    icon = { Text("转", fontWeight = FontWeight.Bold) },
                    label = { Text("转盘") }
                )
                NavigationBarItem(
                    selected = page == 1,
                    onClick = { page = 1 },
                    icon = { Text("战", fontWeight = FontWeight.Bold) },
                    label = { Text("战绩") }
                )
                NavigationBarItem(
                    selected = page == 2,
                    onClick = { page = 2 },
                    icon = { Text("抽", fontWeight = FontWeight.Bold) },
                    label = { Text("幸运") }
                )
                NavigationBarItem(
                    selected = page == 3,
                    onClick = { page = 3 },
                    icon = { Text("账", fontWeight = FontWeight.Bold) },
                    label = { Text("积分记录") }
                )
                NavigationBarItem(
                    selected = page == 4,
                    onClick = { page = 4 },
                    icon = { Text("设", fontWeight = FontWeight.Bold) },
                    label = { Text("设置") }
                )
            }
        }
    ) { padding ->
        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFFF8F2FC), Color(0xFFF3F7F8))))
                .padding(padding)
        ) {
            when (page) {
                0 -> WheelPage(
                    state = state,
                    onSpin = ::spin,
                    onAddPoints = { adjustPositive = true; showAdjust = true },
                    onSubtractPoints = { adjustPositive = false; showAdjust = true },
                    onCreateWheel = { editingWheel = null; showEditor = true },
                    onEditWheel = { editingWheel = it; showEditor = true },
                    onDeleteWheel = { deletingWheel = it }
                )
                1 -> MatchPage(state) { showMatchEntry = true }
                2 -> SpinPage(
                    state = state,
                    onClaim = ::claimFreeSpin,
                    onChooseQuestion = ::chooseTruthQuestion,
                    onFinishTruth = ::finishTruth,
                    onSkipTruth = ::skipTruth,
                    onSetDesignatedQuestion = ::setDesignatedQuestion,
                    onReleaseDeferred = ::releaseDeferredPoints
                )
                3 -> HistoryPage(state)
                else -> SettingsPage(
                    onExport = { exportLauncher.launch("心愿乐园离线备份.json") },
                    onImport = { importLauncher.launch(arrayOf("application/json", "text/plain")) }
                )
            }
        }
    }

    if (showEditor) {
        WheelEditorDialog(
            initial = editingWheel,
            onDismiss = { showEditor = false },
            onSave = { title, options ->
                runCatching { store.saveWheel(editingWheel?.id, title, options) }
                    .onSuccess {
                        state = it
                        showEditor = false
                        message("转盘已保存")
                    }
                    .onFailure { message(it.message ?: "转盘保存失败") }
            }
        )
    }

    deletingWheel?.let { wheel ->
        AlertDialog(
            onDismissRequest = { deletingWheel = null },
            title = { Text("删除这个转盘？") },
            text = { Text("“" + wheel.title + "”将从本机转盘列表中删除，历史记录不会被删除。") },
            confirmButton = {
                Button(onClick = {
                    runCatching { store.deleteWheel(wheel.id) }
                        .onSuccess {
                            state = it
                            deletingWheel = null
                            message("转盘已删除")
                        }
                        .onFailure { message(it.message ?: "删除失败") }
                }) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { deletingWheel = null }) { Text("取消") }
            }
        )
    }

    if (showAdjust) {
        PointsAdjustDialog(
            positive = adjustPositive,
            state = state,
            onDismiss = { showAdjust = false },
            onSave = { delta, note, accountKey ->
                runCatching { store.adjustPoints(delta, note, accountKey) }
                    .onSuccess {
                        state = it
                        showAdjust = false
                        message("积分已保存")
                    }
                    .onFailure { message(it.message ?: "积分调整失败") }
            }
        )
    }

    if (showMatchEntry) {
        MatchEntryDialog(
            state = state,
            onDismiss = { showMatchEntry = false },
            onSettle = { input ->
                runCatching { store.settleMatch(input) }
                    .onSuccess { pair ->
                        state = pair.first
                        showMatchEntry = false
                        matchResult = pair.second
                        page = 2
                        message("战绩结算成功，免费抽奖已加入幸运页面")
                    }
                    .onFailure { message(it.message ?: "战绩结算失败") }
            }
        )
    }

    matchResult?.let { record ->
        MatchResultDialog(record) { matchResult = null }
    }

    result?.let { outcome ->
        WheelResultDialog(outcome) { result = null }
    }
}

@Composable
private fun WheelPage(
    state: OfflineState,
    onSpin: (WheelDefinition) -> Unit,
    onAddPoints: () -> Unit,
    onSubtractPoints: () -> Unit,
    onCreateWheel: () -> Unit,
    onEditWheel: (WheelDefinition) -> Unit,
    onDeleteWheel: (WheelDefinition) -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AppHeader()
        PointsCard(state)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onAddPoints, modifier = Modifier.weight(1f)) {
                Text("+ 增加积分")
            }
            OutlinedButton(onClick = onSubtractPoints, modifier = Modifier.weight(1f)) {
                Text("− 扣除积分")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("我的转盘", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Ink)
                Text("权重越高，抽中的机会越大", style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            TextButton(onClick = onCreateWheel, enabled = state.wheels.size < 20) {
                Text("＋ 新建转盘")
            }
        }
        state.wheels.forEach { wheel ->
            WheelCard(
                wheel = wheel,
                onSpin = { onSpin(wheel) },
                onEdit = { onEditWheel(wheel) },
                onDelete = { onDeleteWheel(wheel) }
            )
        }
        Text(
            "所有抽取结果与积分变化都会自动保存在这台手机上。",
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AppHeader() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("心愿乐园", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
            Text("把每一次随机，都变成一点乐趣", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Surface(color = Color(0xFFE4F2EC), shape = RoundedCornerShape(50)) {
            Text(
                "完全离线",
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                color = Color(0xFF34725D),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun PointsCard(state: OfflineState) {
    Box(
        Modifier.fillMaxWidth()
            .background(
                Brush.linearGradient(listOf(Color(0xFF76519A), Color(0xFF9A78B8), Color(0xFF6C9A91))),
                RoundedCornerShape(26.dp)
            )
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("本地可用积分总额", color = Color(0xFFEFE6F6), style = MaterialTheme.typography.labelLarge)
            Text(state.points.toString(), color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("战绩 " + state.battlePoints, color = Color.White, style = MaterialTheme.typography.labelLarge)
                Text("奖励 " + state.rewardPoints, color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
            Text("两个账户分别记账 · 重启后自动保留", color = Color(0xFFEDE7F2), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun WheelCard(
    wheel: WheelDefinition,
    onSpin: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = CardWhite),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(wheel.title, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, color = Ink)
                Text(wheel.options.size.toString() + " 项", color = Muted, style = MaterialTheme.typography.labelMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val fixedAngle = remember(wheel.id) { mutableFloatStateOf(0f) }
                WheelGraphic(wheel.options.map { it.label }, fixedAngle, Modifier.size(142.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("随机抽取", color = Ink, fontWeight = FontWeight.SemiBold)
                    Text("可自定义选项、权重和积分变化。", color = Muted, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onSpin, modifier = Modifier.fillMaxWidth()) {
                        Text("开始抽取")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onEdit) { Text("编辑") }
                        if (!wheel.system) {
                            TextButton(onClick = onDelete) { Text("删除", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryPage(state: OfflineState) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("积分记录", fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                Text("累计 " + state.history.size + " 条本地记录", color = Muted, style = MaterialTheme.typography.bodySmall)
                PointsCard(state)
            }
        }
        if (state.history.isEmpty()) {
            item {
                EmptyCard("还没有记录", "抽一次转盘，或手动调整积分，记录就会显示在这里。")
            }
        } else {
            items(state.history, key = { it.id }) { entry ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardWhite),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entry.optionLabel, fontWeight = FontWeight.Bold, color = Ink)
                            Text(WalletAccounts.label(entry.accountKey) + " · " + entry.wheelTitle + " · " + formatTime(entry.createdAt), color = Muted, style = MaterialTheme.typography.bodySmall)
                            if (entry.legacy) Text("旧版历史归档 · 不重复计入新账本", color = Muted, style = MaterialTheme.typography.labelSmall)
                            if (entry.note.isNotBlank()) Text(entry.note, color = Muted, style = MaterialTheme.typography.bodySmall)
                            Text("余额 " + entry.balanceAfter + " 积分", color = Muted, style = MaterialTheme.typography.labelSmall)
                        }
                        val sign = when {
                            entry.delta > 0 -> "+"
                            else -> ""
                        }
                        Text(
                            sign + entry.delta + " 分",
                            color = if (entry.delta > 0) Color(0xFF347A61) else if (entry.delta < 0) MaterialTheme.colorScheme.error else Muted,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(onExport: () -> Unit, onImport: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("本地设置", fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
        Card(colors = CardDefaults.cardColors(containerColor = CardWhite), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("数据只保存在本机", fontWeight = FontWeight.Bold, color = Ink)
                Text(
                    "应用不需要账号、登录、聊天或服务器。积分余额、转盘设置、战绩记录和历史流水均保存在手机应用数据中。",
                    color = Muted,
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(color = Color(0xFFE4F2EC), shape = RoundedCornerShape(12.dp)) {
                    Text(
                        "无联网权限 · 无阿里云连接 · 无后台同步",
                        modifier = Modifier.padding(12.dp),
                        color = Color(0xFF34725D),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = CardWhite), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("本地备份", fontWeight = FontWeight.Bold, color = Ink)
                Text("卸载或更换手机前，先导出备份文件；需要恢复时再从本地文件导入。", color = Muted, style = MaterialTheme.typography.bodySmall)
                Button(onClick = onExport, modifier = Modifier.fillMaxWidth()) {
                    Text("导出本地备份")
                }
                OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                    Text("导入本地备份")
                }
            }
        }
        Text("离线版 · SQLite 数据库 · 备份格式 v5", color = Muted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun EmptyCard(title: String, description: String) {
    Card(colors = CardDefaults.cardColors(containerColor = CardWhite), shape = RoundedCornerShape(20.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, fontWeight = FontWeight.Bold, color = Ink)
            Text(description, color = Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun WheelEditorDialog(
    initial: WheelDefinition?,
    onDismiss: () -> Unit,
    onSave: (String, List<WheelOption>) -> Unit
) {
    var title by remember(initial?.id) { mutableStateOf(initial?.title ?: "") }
    var optionsText by remember(initial?.id) {
        mutableStateOf(
            initial?.options?.joinToString("\n") {
                it.label + " | " + it.weight + " | " + it.pointsDelta
            } ?: "选项A | 1 | 0\n选项B | 1 | 0\n选项C | 1 | 0"
        )
    }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建转盘" else "编辑转盘") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(24); error = "" },
                    label = { Text("转盘名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = optionsText,
                    onValueChange = { optionsText = it.take(6000); error = "" },
                    label = { Text("转盘选项") },
                    minLines = 5,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "每行一个选项，格式：名称 | 权重 | 积分变化\n例如：奶茶 | 3 | 0\n权重越大越容易抽中；积分变化可填正数、负数或0。",
                    color = Muted,
                    style = MaterialTheme.typography.bodySmall
                )
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = {
                runCatching { parseOptions(optionsText) }
                    .onSuccess { onSave(title, it) }
                    .onFailure { error = it.message ?: "选项格式不正确" }
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun PointsAdjustDialog(
    positive: Boolean,
    state: OfflineState,
    onDismiss: () -> Unit,
    onSave: (Int, String, String) -> Unit
) {
    var amount by remember { mutableStateOf("10") }
    var note by remember { mutableStateOf("") }
    var accountKey by remember { mutableStateOf(WalletAccounts.REWARD) }
    val currentPoints = if (accountKey == WalletAccounts.BATTLE) state.battlePoints else state.rewardPoints
    val value = amount.toIntOrNull()
    val valid = value != null && value in 1..1_000_000 && (positive || value <= currentPoints)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (positive) "增加积分" else "扣除积分") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("选择积分账户")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = accountKey == WalletAccounts.BATTLE,
                        onClick = { accountKey = WalletAccounts.BATTLE },
                        label = { Text("战绩 " + state.battlePoints) }
                    )
                    FilterChip(
                        selected = accountKey == WalletAccounts.REWARD,
                        onClick = { accountKey = WalletAccounts.REWARD },
                        label = { Text("奖励 " + state.rewardPoints) }
                    )
                }
                Text("当前账户余额：" + currentPoints + " 积分")
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it.filter { character -> character.isDigit() }.take(7) },
                    label = { Text("积分数量") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(80) },
                    label = { Text("备注（可不填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = valid,
                onClick = {
                    val n = value ?: return@Button
                    onSave(if (positive) n else -n, note, accountKey)
                }
            ) { Text("确认保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun parseOptions(raw: String): List<WheelOption> {
    val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
    require(lines.size in 2..32) { "每个转盘需要2到32个选项" }
    return lines.map { line ->
        val parts = line.split('|').map { it.trim() }
        require(parts.size in 1..3) { "每行最多填写：名称 | 权重 | 积分变化" }
        val label = parts[0]
        val weightText = parts.getOrNull(1).orEmpty()
        val deltaText = parts.getOrNull(2).orEmpty()
        val weight = if (weightText.isBlank()) 1 else weightText.toIntOrNull()
            ?: throw IllegalArgumentException("权重必须填写数字")
        val delta = if (deltaText.isBlank()) 0 else deltaText.toIntOrNull()
            ?: throw IllegalArgumentException("积分变化必须填写数字")
        WheelOption(UUID.randomUUID().toString(), label, weight, delta)
    }
}

private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
