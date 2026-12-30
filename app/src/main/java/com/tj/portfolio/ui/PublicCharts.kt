package com.tj.portfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tj.portfolio.domain.PublicChart
import com.tj.portfolio.domain.PublicHolding
import com.tj.portfolio.domain.PublicSlice
import com.tj.portfolio.domain.PublicView
import com.tj.portfolio.util.Fmt
import kotlin.math.abs

private val OtherSlice = Color(0xFF7F8A97)
private val CashSlice = Color(0xFFBFC7D1)

/**
 * ONE CHART AT A TIME, the choice remembered (2026-12-30, F40). Plain boxes, no animation. The
 * value-over-time line, and the price history it needs, is loaded only once "Over time" is chosen.
 */
@Composable
internal fun PublicChartsCard(
    holdings: List<PublicHolding>, cash: Double, total: Double, chart: PublicChart, dayWord: String,
    onChart: (PublicChart) -> Unit, onOpen: (String) -> Unit, overTime: @Composable () -> Unit
) {
    val slices = remember(holdings, cash) { PublicView.slices(holdings, cash) }
    if (total <= 0.0 || slices.isEmpty()) return
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            ChoiceChips(listOf("Size", dayWord, "Total", "Over time"), chart.ordinal) { onChart(PublicChart.entries[it]) }
            Spacer(Modifier.height(6.dp))
            when (chart) {
                PublicChart.SIZE -> SizeChart(slices, onOpen)
                PublicChart.TODAY -> MoversChart(holdings, false, dayWord)
                PublicChart.TOTAL -> MoversChart(holdings, true, "Total gain")
                PublicChart.TIME -> overTime()
            }
        }
    }
}

@Composable
private fun SizeChart(slices: List<PublicSlice>, onOpen: (String) -> Unit) {
    // By place, not by name as [Avatar] does: here every part must differ from its neighbours.
    fun color(i: Int, s: PublicSlice) = when {
        s.label == "Cash" && i == slices.lastIndex -> CashSlice
        i >= PublicView.MAX_SLICES -> OtherSlice
        else -> AvatarPalette[i % AvatarPalette.size]
    }
    val spoken = "Largest: " + slices.take(3).joinToString(", ") { "${it.label} ${Math.round(it.share * 100)} percent" }
    Column {
        Row(
            Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(4.dp))
                .semantics { contentDescription = spoken }
        ) {
            slices.forEachIndexed { i, s ->
                // A weight of zero throws; the 1 dp at the end keeps two parts apart.
                Box(
                    Modifier.weight(s.share.toFloat().coerceIn(0.002f, 1f)).fillMaxHeight()
                        .padding(end = if (i < slices.lastIndex) 1.dp else 0.dp).background(color(i, s))
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        slices.forEachIndexed { i, s ->
            Row(
                Modifier.fillMaxWidth()
                    .then(if (s.symbol != null) Modifier.clickable { onOpen(s.symbol) }.heightIn(min = 48.dp) else Modifier.heightIn(min = 36.dp)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(12.dp).background(color(i, s), CircleShape))
                Spacer(Modifier.width(10.dp))
                Text(s.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sharePct(s.share), Modifier.width(76.dp), textAlign = TextAlign.End, maxLines = 1)
                AutoFitNumber(
                    Fmt.usd(s.value), MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f),
                    fontWeight = FontWeight.Normal, textAlign = TextAlign.End
                )
            }
        }
    }
}

/** Bars left (loss) and right (gain) of a middle line. The number always carries its sign. */
@Composable
private fun MoversChart(holdings: List<PublicHolding>, total: Boolean, title: String) {
    fun money(h: PublicHolding) = (if (total) h.gain else h.dayGain) ?: 0.0
    val rows = remember(holdings, total) { PublicView.movers(holdings, total) }
    if (rows.isEmpty()) {
        Text(
            if (total) "Public gives no cost for these holdings." else "No change to show.",
            Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    val max = rows.maxOf { abs(money(it)) }
    val spoken = "$title: best ${rows.first().symbol} ${Fmt.usdSigned(money(rows.first()))}" +
        if (rows.size > 1) ", worst ${rows.last().symbol} ${Fmt.usdSigned(money(rows.last()))}" else ""
    val up = greenText
    val down = redText
    Column(Modifier.semantics { contentDescription = spoken }) {
        if (rows.size < holdings.size && holdings.size > 10) Text(
            "The 5 best and the 5 worst", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        rows.forEach { h ->
            val v = money(h)
            val frac = (abs(v) / max).toFloat().coerceIn(0f, 1f)
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    h.symbol, Modifier.weight(0.8f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Box(Modifier.weight(1f).height(14.dp), contentAlignment = Alignment.CenterEnd) {
                    if (v < 0) Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(down, RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp)))
                }
                Box(Modifier.width(1.dp).height(22.dp).background(MaterialTheme.colorScheme.outline))
                Box(Modifier.weight(1f).height(14.dp), contentAlignment = Alignment.CenterStart) {
                    if (v > 0) Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(up, RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)))
                }
                Spacer(Modifier.width(8.dp))
                AutoFitNumber(
                    gainText(v, if (total) h.gainPct else h.dayPct), if (v < 0) down else up, Modifier.weight(1.6f),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Normal, textAlign = TextAlign.End
                )
            }
        }
    }
}
