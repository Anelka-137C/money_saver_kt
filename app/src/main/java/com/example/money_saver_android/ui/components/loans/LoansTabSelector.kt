package com.example.money_saver_android.ui.components.loans

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.money_saver_android.i18n.t
import com.example.money_saver_android.ui.theme.BorderColor
import com.example.money_saver_android.ui.theme.CardBackground
import com.example.money_saver_android.ui.theme.GreenAccent
import com.example.money_saver_android.ui.theme.TextSecondary
import com.example.money_saver_android.viewmodel.LoansTab

private val InactiveTabIconColor = Color(0xFF7DD3FC)

@Composable
fun LoansTabSelector(
    selectedTab: LoansTab,
    onTabSelected: (LoansTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val tabs = listOf(
        Triple(LoansTab.PENDING, "loans.tabs.pending", "tab_loans_pending"),
        Triple(LoansTab.HISTORY, "loans.tabs.history", "tab_loans_history"),
        Triple(LoansTab.PERSONS, "loans.tabs.persons", "tab_loans_persons")
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(CardBackground)
            .border(1.dp, BorderColor, RoundedCornerShape(50))
            .padding(4.dp)
            .testTag("loans_tab_selector"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEach { (tab, labelKey, tag) ->
            val isSelected = selectedTab == tab
            val iconColor = if (isSelected) Color.Black else InactiveTabIconColor
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) GreenAccent else Color.Transparent)
                    .clickable { onTabSelected(tab) }
                    .padding(horizontal = 4.dp)
                    .testTag(tag),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                LoansTabIcon(tab = tab, color = iconColor)
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = t(labelKey),
                    color = if (isSelected) Color.Black else TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LoansTabIcon(
    tab: LoansTab,
    color: Color
) {
    Canvas(modifier = Modifier.size(14.dp)) {
        val strokeWidth = 1.4.dp.toPx()
        when (tab) {
            LoansTab.PENDING -> {
                val radius = (size.minDimension / 2f) - strokeWidth
                drawCircle(
                    color = color,
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokeWidth)
                )
                drawLine(
                    color = color,
                    start = center,
                    end = Offset(center.x, center.y - radius * 0.55f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = color,
                    start = center,
                    end = Offset(center.x + radius * 0.45f, center.y + radius * 0.2f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round
                )
            }
            LoansTab.HISTORY -> {
                val left = 1.5.dp.toPx()
                val y1 = 3.dp.toPx()
                val y2 = 6.5.dp.toPx()
                val y3 = 10.dp.toPx()
                drawLine(
                    color = color,
                    start = Offset(left, y1),
                    end = Offset(size.width - 1.5.dp.toPx(), y1),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = color,
                    start = Offset(left, y2),
                    end = Offset(size.width * 0.52f, y2),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = color,
                    start = Offset(left, y3),
                    end = Offset(size.width * 0.42f, y3),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round
                )
                val clockCenter = Offset(size.width * 0.72f, size.height * 0.7f)
                val clockRadius = 2.8.dp.toPx()
                drawCircle(
                    color = color,
                    radius = clockRadius,
                    center = clockCenter,
                    style = Stroke(width = 1.2.dp.toPx())
                )
                drawLine(
                    color = color,
                    start = clockCenter,
                    end = Offset(clockCenter.x, clockCenter.y - clockRadius * 0.5f),
                    strokeWidth = 1.1.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = color,
                    start = clockCenter,
                    end = Offset(clockCenter.x + clockRadius * 0.45f, clockCenter.y + clockRadius * 0.2f),
                    strokeWidth = 1.1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            LoansTab.PERSONS -> {
                val headRadius = size.minDimension * 0.19f
                drawCircle(
                    color = color,
                    radius = headRadius,
                    center = Offset(center.x, size.height * 0.33f),
                    style = Stroke(width = strokeWidth)
                )
                val arcWidth = size.width * 0.72f
                val arcHeight = size.height * 0.42f
                drawArc(
                    color = color,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset((size.width - arcWidth) / 2f, size.height * 0.62f),
                    size = Size(arcWidth, arcHeight),
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            }
        }
    }
}
