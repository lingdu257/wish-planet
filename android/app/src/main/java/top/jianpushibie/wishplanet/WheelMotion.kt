package top.jianpushibie.wishplanet

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val wheelColors=listOf(Color(0xFF9571B4),Color(0xFF82AF9A),Color(0xFF84A6C6),Color(0xFFD29AB5),Color(0xFFC9A66B),Color(0xFFAC90CB))

/** Visual animation of a confirmed server result, not a source of award randomness. */
internal data class WheelOutcome(val labels:List<String>,val index:Int,val title:String,val detail:String,val designated:Boolean=false)

@Composable
internal fun WheelGraphic(labels:List<String>,angle:State<Float>,modifier:Modifier=Modifier) {
    val n=labels.size.coerceAtLeast(2)
    val labelCos=remember(n) {
        FloatArray(n) { index ->
            val radians=Math.toRadians((-90f+index*360f/n).toDouble())
            cos(radians).toFloat()
        }
    }
    val labelSin=remember(n) {
        FloatArray(n) { index ->
            val radians=Math.toRadians((-90f+index*360f/n).toDouble())
            sin(radians).toFloat()
        }
    }
    val displayLabels=remember(labels) {
        labels.mapIndexed { index,label ->
            if(labels.size>16) (index+1).toString()
            else label.take(if(labels.size<=6) 6 else 3)
        }
    }
    BoxWithConstraints(modifier.aspectRatio(1f)) {
        val density=LocalDensity.current
        val diameterPx=with(density){minOf(maxWidth,maxHeight).toPx()}
        val radiusPx=diameterPx*0.44f
        val labelDistancePx=radiusPx*0.69f
        val labelFontSize=(
            (radiusPx*if(n>16) .085f else .13f).coerceAtLeast(9f) /
                density.density / density.fontScale
        ).sp
        Box(Modifier.fillMaxSize().graphicsLayer { rotationZ=angle.value }) {
            // The sector surface is rasterized once; the animation changes only layer transforms.
            Canvas(Modifier.fillMaxSize()) {
                val radius=size.minDimension*0.44f
                val c=center
                val start=-90f-180f/n
                drawCircle(Color(0xFFE6D8EF),radius+8.dp.toPx(),c)
                for(i in 0 until n) drawArc(wheelColors[i%wheelColors.size],start+i*360f/n,360f/n-1.2f,true,
                    Offset(c.x-radius,c.y-radius),Size(radius*2,radius*2))
                drawCircle(Color.White,radius*.20f,c)
                drawCircle(Color(0xFFC9B3DB),radius*.11f,c)
            }
            // Each Text node is laid out once. Nested counter-rotation keeps glyphs upright
            // while the parent layer moves their centers around the wheel.
            displayLabels.forEachIndexed { index,label ->
                Text(
                    text=label,
                    modifier=Modifier.align(Alignment.Center).graphicsLayer {
                        translationX=labelCos[index]*labelDistancePx
                        translationY=labelSin[index]*labelDistancePx
                        rotationZ=-angle.value
                    },
                    color=Color(0xFF180F21),
                    fontSize=labelFontSize,
                    fontWeight=FontWeight.Bold,
                    textAlign=TextAlign.Center,
                    maxLines=1,
                    softWrap=false
                )
            }
        }
        // The fixed pointer stays outside the rotating layer.
        Canvas(Modifier.fillMaxSize()) {
            val radius=size.minDimension*0.44f
            val c=center
            val p=Path().apply{
                moveTo(c.x-10.dp.toPx(),c.y-radius-12.dp.toPx())
                lineTo(c.x+10.dp.toPx(),c.y-radius-12.dp.toPx())
                lineTo(c.x,c.y-radius+14.dp.toPx())
                close()
            }
            drawPath(p,Color(0xFF64467E))
        }
    }
}

@Composable
internal fun WheelResultDialog(result:WheelOutcome,close:()->Unit) {
    val rotation=remember(result){Animatable(0f)}
    val rotationState=remember(rotation){rotation.asState()}
    var done by remember(result){mutableStateOf(result.designated)}
    LaunchedEffect(result) {
        if(!result.designated) {
            val n=result.labels.size.coerceAtLeast(2)
            val stop=(360f-(result.index.coerceIn(0,n-1)*360f/n))%360f
            rotation.animateTo(360f*4+stop,tween(2400,easing=CubicBezierEasing(.14f,.58f,.12f,1f)))
            done=true
        }
    }
    AlertDialog(onDismissRequest={if(done)close()},title={Text(if(result.designated)"管理员指定" else "幸运转盘")},
        text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if(!result.designated) {
                    WheelGraphic(result.labels, rotationState, Modifier.sizeIn(maxWidth = (LocalConfiguration.current.screenHeightDp * 0.34f).dp.coerceIn(120.dp, 256.dp)).fillMaxWidth())
                    Text(if(result.labels.size<=12)result.labels.joinToString(" · ") else "共 "+result.labels.size+" 个选项 · 编号对应当前选项",style=MaterialTheme.typography.bodySmall)
                    Text("动画只展示服务器结果，扇区大小不代表真实概率。",style=MaterialTheme.typography.bodySmall)
                }
                Text(if(done)result.title else "转盘旋转中",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                if(done)Text(result.detail)
            }
        },confirmButton={Button(enabled=done,onClick=close){Text("完成")}})
}

internal val settlementLabels=listOf("真心话")+(1..10).map{"+$it"}

internal fun outcomeFor(path:String,body:org.json.JSONObject,result:org.json.JSONObject,
                        rules:org.json.JSONObject?):WheelOutcome? {
    if(path=="/spin/claim") {
        val truth=result.optString("kind")=="truth"
        val pts=result.optInt("points")
        return WheelOutcome(settlementLabels,if(truth)0 else pts,
            if(truth)"真心话 · "+(if(result.optString("asker")=="admin")"老板提问" else "陪玩提问") else "+$pts 积分",
            if(truth)"进入本局记录，开启第二轮选题转盘。" else "已入账 "+result.optInt("credited")+" 分")
    }
    if(path.startsWith("/spin/")&&path.endsWith("/topic")) {
        val q=result.optInt("question",-1)
        if(q !in truthQuestions.indices)return null
        return WheelOutcome(truthThemes,q/10,truthQuestions[q],
            if(result.optString("mode")=="designated")"指定题目" else "随机选题",result.optString("mode")=="designated")
    }
    if(path=="/draw/free"||path=="/draw/custom") {
        val prizes=rules?.optJSONArray("prizes") ?: return null
        val prize=result.optJSONObject("prize")
        val prizeId=prize?.optString("id").orEmpty()
        val selected=if(path=="/draw/free") (0 until prizes.length()).mapNotNull{prizes.optJSONObject(it)}
            else {
                val ids=body.optJSONArray("prize_ids") ?: return null
                (0 until ids.length()).mapNotNull{id->
                    val wanted=ids.optString(id)
                    (0 until prizes.length()).mapNotNull{prizes.optJSONObject(it)}.firstOrNull{it.optString("id")==wanted}
                }
            }
        if(selected.isEmpty())return null
        val labels=selected.map{it.optString("name")}+listOf("未中")
        val hitIndex=selected.indexOfFirst{it.optString("id")==prizeId}
        val index=if(hitIndex>=0)hitIndex else labels.lastIndex
        return WheelOutcome(labels,index,
            prize?.optString("name")?.takeIf{it.isNotBlank()} ?: "本次未中",
            when {
                prize==null -> "本次未中奖；未中安慰积分及保底按服务器记录处理。"
                path=="/draw/custom" -> "获得兑换机会；自愿使用20战绩积分兑换，或免费放弃。"
                else -> "免费宝箱中奖，已生成待兑现奖励订单。"
            })
    }
    if(path=="/game/cards/rare-open") {
        val list=result.optJSONArray("options") ?: return null
        val labels=(0 until list.length()).map{list.optJSONObject(it)?.optString("label").orEmpty()}
        val index=(0 until list.length()).firstOrNull{list.optJSONObject(it)?.optInt("code")==result.optInt("code")} ?: return null
        return WheelOutcome(labels,index,result.optString("name"),"免费获得道具，已放入背包。")
    }
    if(path=="/wheel/recommend") {
        val list=result.optJSONArray("options") ?: return null
        val labels=(0 until list.length()).map{list.optJSONObject(it)?.optString("label").orEmpty()}
        val index=(0 until list.length()).firstOrNull{list.optJSONObject(it)?.optString("value")==result.optString("value")} ?: return null
        return WheelOutcome(labels,index,result.optString("label"),"推荐内容，确认后使用。",result.optString("mode")=="designated")
    }
    if(path=="/admin/game/offers") {
        val groups=rules?.optJSONArray("penalties") ?: return null
        val level=result.optInt("level",body.optInt("level",1))
        if(level !in 1..groups.length())return null
        val list=groups.optJSONArray(level-1) ?: return null
        val offset=(0 until level-1).sumOf{groups.optJSONArray(it)?.length()?:0}
        val index=result.optInt("task",-1)-offset
        if(index !in 0 until list.length())return null
        val labels=(0 until list.length()).map{list.optString(it)}
        return WheelOutcome(labels,index,labels[index],"自愿挑战邀请",body.has("task"))
    }
    return null
}
