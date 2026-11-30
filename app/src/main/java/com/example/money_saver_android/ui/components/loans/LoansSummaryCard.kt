package com.example.money_saver_android.ui.components.loans

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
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
import com.example.money_saver_android.data.Currency
import com.example.money_saver_android.domain.CurrencyFormatter
import com.example.money_saver_android.i18n.t
import com.example.money_saver_android.ui.theme.BorderColor
import com.example.money_saver_android.ui.theme.CardBackground
import com.example.money_saver_android.ui.theme.FieldBackground
import com.example.money_saver_android.ui.theme.GreenAccent
import com.example.money_saver_android.ui.theme.GreenLight
import com.example.money_saver_android.ui.theme.TextPrimary
import com.example.money_saver_android.ui.theme.TextSecondary

private val LoanPurpleAccent = Color(0xFFA855F7)
private val LoanSkyAccent = Color(0xFF38BDF8)

enum class LoansSummaryVariant {
    PENDING,
    HISTORY,
    PERSONS
}

@Composable
fun LoansSummaryCard(
    primaryAmount: Double,
    secondaryAmount: Double,
    currency: Currency,
    variant: LoansSummaryVariant = LoansSummaryVariant.PENDING,
    isSearchVisible: Boolean = false,
    onToggleSearchClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val accentColor = when (variant) {
        LoansSummaryVariant.PENDING -> LoanPurpleAccent
        LoansSummaryVariant.HISTORY -> GreenAccent
        LoansSummaryVariant.PERSONS -> LoanSkyAccent
    }
    val primaryLabel = t(
        when (variant) {
            LoansSummaryVariant.PENDING -> "loans.summary.total_receivable"
            LoansSummaryVariant.HISTORY -> "loans.summary.total_lent"
            LoansSummaryVariant.PERSONS -> "loans.summary.total_lent"
        }
    )
    val secondaryLabel = t(
        when (variant) {
            LoansSummaryVariant.PENDING -> "loans.summary.paid"
            LoansSummaryVariant.HISTORY -> "loans.summary.total_paid"
            LoansSummaryVariant.PERSONS -> "loans.summary.total_pending"
        }
    )
    val primaryTestTag = when (variant) {
        LoansSummaryVariant.PENDING -> "text_loans_total_receivable"
        LoansSummaryVariant.HISTORY -> "text_loans_history_total_lent"
        LoansSummaryVariant.PERSONS -> "text_loans_persons_total_lent"
    }
    val secondaryTestTag = when (variant) {
        LoansSummaryVariant.PENDING -> "text_loans_total_paid"
        LoansSummaryVariant.HISTORY -> "text_loans_history_total_paid"
        LoansSummaryVariant.PERSONS -> "text_loans_persons_total_pending"
    }
    val iconTestTag = when (variant) {
        LoansSummaryVariant.PENDING -> "icon_loans_summary_pending"
        LoansSummaryVariant.HISTORY -> "icon_loans_summary_history"
        LoansSummaryVariant.PERSONS -> "icon_loans_summary_persons"
    }
    val secondaryAmountColor = if (variant == LoansSummaryVariant.PERSONS) LoanSkyAccent else GreenLight

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("card_loans_summary"),
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, BorderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f))
                    .testTag(iconTestTag),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(22.dp)) {
                    val stroke = Stroke(width = 2.dp.toPx())
                    when (variant) {
                        LoansSummaryVariant.HISTORY -> {
                            val barWidth = 5.5.dp.toPx()
                            val radius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                            drawRoundRect(
                                color = accentColor,
                                topLeft = Offset(4.dp.toPx(), 9.dp.toPx()),
                                size = Size(barWidth, size.height - 11.dp.toPx()),
                                cornerRadius = radius,
                                style = stroke
                            )
                            drawRoundRect(
                                color = accentColor,
                                topLeft = Offset(12.5.dp.toPx(), 4.dp.toPx()),
                                size = Size(barWidth, size.height - 6.dp.toPx()),
                                cornerRadius = radius,
                                style = stroke
                            )
                        }
                        LoansSummaryVariant.PERSONS -> {
                            val headRadius = 3.2.dp.toPx()
                            drawCircle(
                                color = accentColor,
                                radius = headRadius,
                                center = Offset(size.width * 0.42f, size.height * 0.34f),
                                style = stroke
                            )
                            drawArc(
                                color = accentColor,
                                startAngle = 180f,
                                sweepAngle = 180f,
                                useCenter = false,
                                topLeft = Offset(2.dp.toPx(), size.height * 0.58f),
                                size = Size(size.width * 0.62f, size.height * 0.45f),
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                            )
                            drawCircle(
                                color = accentColor,
                                radius = 2.4.dp.toPx(),
                                center = Offset(size.width * 0.74f, size.height * 0.38f),
                                style = Stroke(width = 1.6.dp.toPx())
                            )
                            drawArc(
                                color = accentColor,
                                startAngle = 200f,
                                sweepAngle = 140f,
                                useCenter = false,
                                topLeft = Offset(size.width * 0.56f, size.height * 0.62f),
                                size = Size(size.width * 0.36f, size.height * 0.35f),
                                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                        LoansSummaryVariant.PENDING -> {
                            drawRoundRect(
                                color = accentColor,
                                topLeft = Offset(1.dp.toPx(), 4.dp.toPx()),
                                size = Size(size.width - 2.dp.toPx(), size.height - 7.dp.toPx()),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                                style = stroke
                            )
                            drawCircle(
                                color = accentColor,
                                radius = 1.8.dp.toPx(),
                                center = Offset(size.width * 0.76f, size.height * 0.52f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1.25f)) {
                Text(
                    text = primaryLabel,
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = CurrencyFormatter.format(primaryAmount, currency),
                    color = TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(primaryTestTag)
                )
            }

            Box(
                modifier = Modifier
                    .padding(horizontal = 10.dp)
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(BorderColor)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = secondaryLabel,
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = CurrencyFormatter.format(secondaryAmount, currency),
                    color = secondaryAmountColor,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(secondaryTestTag)
                )
            }

            if (variant == LoansSummaryVariant.PENDING && onToggleSearchClick != null) {
                Spacer(modifier = Modifier.width(10.dp))
                val buttonBg = if (isSearchVisible) {
                    LoanPurpleAccent.copy(alpha = 0.18f)
                } else {
                    FieldBackground
                }
                val buttonBorder = if (isSearchVisible) {
                    LoanPurpleAccent.copy(alpha = 0.7f)
                } else {
                    BorderColor
                }
                val iconTint = if (isSearchVisible) LoanPurpleAccent else TextSecondary
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(buttonBg)
                        .border(1.dp, buttonBorder, RoundedCornerShape(12.dp))
                        .clickable(onClick = onToggleSearchClick)
                        .testTag("btn_toggle_pending_loans_search"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = t("loans.actions.search_by_person"),
                        tint = iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
