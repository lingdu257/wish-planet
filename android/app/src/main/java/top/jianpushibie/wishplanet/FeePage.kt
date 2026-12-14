package top.jianpushibie.wishplanet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.util.UUID

private fun yuan(cents: Int): String = "¥" + (cents / 100) + "." + (cents % 100).toString().padStart(2, '0')
private fun safeId(s: String): Boolean = s.matches(Regex("[A-Za-z0-9_-]{8,128}"))
private fun stateLabel(s: String): String = when(s) {
    "offered" -> "待选择（默认现金）"
    "chosen" -> "已选择结算方式"
    "settled" -> "已记录结算"
    "pending" -> "退款待确认"
    "cancelled" -> "已取消"
    "paid" -> "已记录外部退款"
    else -> "未知状态"
}

@Composable
internal fun FeeIntro(admin: Boolean, heart: Int, enabled: Boolean,
                      propose: (String, JSONObject, String) -> Unit) {
    var input by remember { mutableStateOf("") }
    val feeId = remember { UUID.randomUUID().toString() }
    val amount = input.toIntOrNull()
    val valid = amount != null && amount in 1..(if(admin) 1000000 else minOf(heart,100000))
    Panel {
        Text("陪玩费与心愿本金", fontWeight = FontWeight.Bold)
        Text("正常陪玩费用与游戏结果无关；现金为默认结算方式。仅陪玩本人可选择转换。")
        Text("1元 = 10心愿本金积分。未使用的本金可申请退款。")
        Text("可用本金：$heart 积分（" + yuan(heart * 10) + "）")
        Text("本应用仅记录外部现金支付及退款，不实际转账。")
        OutlinedTextField(input, { input = it.filter { c -> c in '0'..'9' }.take(7) },
            label = { Text(if (admin) "应付费用（分，100分=1元）" else "退款本金积分") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
        if (amount != null) Text("金额：" + yuan(if (admin) amount else amount * 10))
        Button(enabled = enabled && valid, onClick = {
            val n = amount ?: return@Button
            if(admin) propose("/admin/fees", JSONObject().put("fee_id",feeId).put("cents",n),
                "创建应付陪玩费 " + yuan(n) + "；不默认转换积分。")
            else propose("/refunds",JSONObject().put("points",n),
                "申请退款 " + yuan(n*10) + "，暂时锁定 $n 本金积分；这不是自动到账。")
        }, modifier = Modifier.fillMaxWidth()) { Text(if(admin) "创建账单" else "申请退款") }
        if(admin) Text("同一表单使用固定账单编号。新建下一笔前请切换页面重新打开。")
    }
}

@Composable
internal fun FeeRecord(fee: JSONObject, admin: Boolean, enabled: Boolean,
                       propose: (String, JSONObject, String) -> Unit) {
    val id = fee.optString("id")
    val cents = fee.optInt("cents")
    val selected = fee.optInt("selected")
    val state = fee.optString("state")
    val open = state in listOf("offered","chosen")
    var points by remember(id, selected) { mutableStateOf(selected.toString()) }
    var reference by remember(id) { mutableStateOf("") }
    val n = points.toIntOrNull()
    val valid = n != null && n in 0..minOf(cents/10,100000)
    Panel {
        Text("账单 " + yuan(cents), fontWeight = FontWeight.Bold)
        Text(stateLabel(state))
        Text("现金：" + yuan(cents-selected*10) + " · 转换本金：$selected 积分")
        Text("编号：$id", style = MaterialTheme.typography.bodySmall)
        if(state == "settled") {
            Text("已记录的本金剩余：" + fee.optInt("remaining") + " 积分")
            Text("赠送额度：" + fee.optInt("bonus") + " 积分 · 已释放：" + fee.optInt("released") + " 积分")
            Text("剩余本金明细可能包含待退款或待兑现的锁定额度；以首页可用余额为准。")
        }
        if(open && !safeId(id)) Text("旧账单编号格式不支持本版操作，请管理员核验。")
        if(open && safeId(id)) {
            if(!admin) {
                OutlinedTextField(points,{points=it.filter { c -> c in '0'..'9' }.take(6)},
                    label={Text("自愿转换积分（填0为现金）")},singleLine=true,enabled=enabled,
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
                    modifier=Modifier.fillMaxWidth())
                if(valid) Text("转换后现金：" + yuan(cents-(n ?: 0)*10))
                Button(enabled=enabled && valid,onClick={
                    val p=n ?: return@Button
                    propose("/fees/$id/choose",JSONObject().put("points",p),
                        "确认本账单：现金 "+yuan(cents-p*10)+"，自愿转换 $p 本金积分。")
                }){Text("确认结算方式")}
                OutlinedButton(enabled=enabled,onClick={
                    propose("/fees/$id/choose",JSONObject().put("points",0),"选择全部现金 "+yuan(cents)+"，不转换本金。")
                }){Text("全部现金")}
            } else {
                Text("请先在外部完成实际应付现金的支付，再录入不含隐私的唯一付款记录编号。")
                OutlinedTextField(reference,{reference=it.take(128)},label={Text("付款记录编号（至少8字符）")},
                    singleLine=true,enabled=enabled,modifier=Modifier.fillMaxWidth())
                Button(enabled=enabled && reference.trim().length in 8..128,onClick={
                    propose("/admin/fees/$id/settle",JSONObject().put("expected_points",selected)
                        .put("payment_ref",reference.trim()),
                        "确认已完成外部支付 "+yuan(cents-selected*10)+"；记录本人已选择的 $selected 本金积分。")
                }){Text("确认已结算")}
            }
        }
    }
}

@Composable
internal fun RefundRecord(refund: JSONObject, admin: Boolean, enabled: Boolean,
                          propose: (String, JSONObject, String) -> Unit) {
    val id=refund.optString("id")
    val state=refund.optString("state")
    val points=refund.optInt("points")
    var reference by remember(id){mutableStateOf("")}
    Panel {
        Text("退款 "+yuan(points*10),fontWeight=FontWeight.Bold)
        Text(stateLabel(state)+" · $points 本金积分")
        Text("编号：$id",style=MaterialTheme.typography.bodySmall)
        if(state=="pending" && safeId(id)) {
            if(admin) {
                Text("实际完成外部退款后才能登记，不代表应用内自动到账。")
                OutlinedTextField(reference,{reference=it.take(128)},label={Text("退款记录编号（至少8字符）")},
                    singleLine=true,enabled=enabled,modifier=Modifier.fillMaxWidth())
                Button(enabled=enabled && reference.trim().length in 8..128,onClick={
                    propose("/admin/refunds/$id/paid",JSONObject().put("payment_ref",reference.trim()),
                        "确认已经实际退还 "+yuan(points*10)+"，关闭该笔退款记录。")
                }){Text("确认已实际退款")}
            } else {
                OutlinedButton(enabled=enabled,onClick={
                    propose("/refunds/$id/cancel",JSONObject(),"取消待支付退款，恢复 $points 本金积分。")
                }){Text("取消退款")}
            }
        }
    }
}
