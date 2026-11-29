package com.example.money_saver_android.ui.components.loans

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import com.example.money_saver_android.ui.theme.GreenAccent
import com.example.money_saver_android.ui.theme.GreenLight
import com.example.money_saver_android.ui.theme.TextPrimary
import com.example.money_saver_android.ui.theme.TextSecondary

private val LoanPurpleAccent = Color(0xFFA855F7)

enum class LoansSummaryVariant {
    PENDING,
    HISTORY
}

@Composable
fun LoansSummaryCard(
    primaryAmount: Double,
    secondaryAmount: Double,
    currency: Currency,
    variant: LoansSummaryVariant = LoansSummaryVariant.PENDING,
    modifier: Modifier = Modifier
) {
    val isHistory = variant == LoansSummaryVariant.HISTORY
    val accentColor = if (isHistory) GreenAccent else LoanPurpleAccent
    val primaryLabel = t(if (isHistory) "loans.summary.total_lent" else "loans.summary.total_receivable")
    val secondaryLabel = t(if (isHistory) "loans.summary.total_paid" else "loans.summary.paid")
    val primaryTestTag = if (isHistory) "text_loans_history_total_lent" else "text_loans_total_receivable"
    val secondaryTestTag = if (isHistory) "text_loans_history_total_paid" else "text_loans_total_paid"
    val iconTestTag = if (isHistory) "icon_loans_summary_history" else "icon_loans_summary_pending"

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
                    if (isHistory) {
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
                    } else {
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

            Spacer(modifier = Modifier.width(14.dp))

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
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(primaryTestTag)
                )
            }

            Box(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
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
                    color = GreenLight,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(secondaryTestTag)
                )
            }
        }
    }
}
