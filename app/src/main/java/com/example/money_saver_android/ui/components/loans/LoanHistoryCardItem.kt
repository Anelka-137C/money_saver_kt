package com.example.money_saver_android.ui.components.loans

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.money_saver_android.data.Currency
import com.example.money_saver_android.domain.CurrencyFormatter
import com.example.money_saver_android.domain.model.Loan
import com.example.money_saver_android.domain.usecase.formatLoanShortDate
import com.example.money_saver_android.i18n.LocalI18nManager
import com.example.money_saver_android.i18n.t
import com.example.money_saver_android.ui.theme.BorderColor
import com.example.money_saver_android.ui.theme.CardBackground
import com.example.money_saver_android.ui.theme.GreenAccent
import com.example.money_saver_android.ui.theme.TextPrimary
import com.example.money_saver_android.ui.theme.TextSecondary

@Composable
fun LoanHistoryCardItem(
    loan: Loan,
    currency: Currency,
    onReactivateClick: () -> Unit,
    onPaymentHistoryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val language = LocalI18nManager.current.currentLanguage
    val formattedSettledDate = loan.settledDateIso
        ?.let { formatLoanShortDate(it, language) }
        .orEmpty()
    val safeAmountLent = if (loan.amountLent.isFinite() && loan.amountLent > 0.0) loan.amountLent else 0.0
    val summaryAmounts = "${CurrencyFormatter.format(safeAmountLent, currency)} • " +
        "${t("loans.card.paid")}: ${CurrencyFormatter.format(loan.paidAmount, currency)}"

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("loan_history_card_${loan.id}"),
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, BorderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LoanPersonAvatar(personName = loan.personName)

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = loan.personName,
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = summaryAmounts,
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("loan_history_amounts_${loan.id}")
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LoanSettledBadge(loanId = loan.id)
                if (formattedSettledDate.isNotEmpty()) {
                    Text(
                        text = formattedSettledDate,
                        color = TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        modifier = Modifier.testTag("loan_history_date_${loan.id}")
                    )
                }
            }

            Box {
                var menuExpanded by remember { mutableStateOf(false) }
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("btn_options_history_loan_${loan.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = t("loans.options.options_content_desc"),
                        tint = TextSecondary
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier
                        .background(CardBackground)
                        .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
                ) {
                    DropdownMenuItem(
                        text = { Text(t("loans.options.reactivate"), color = TextPrimary) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = GreenAccent
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onReactivateClick()
                        },
                        modifier = Modifier.testTag("btn_reactivate_loan_${loan.id}")
                    )
                    DropdownMenuItem(
                        text = { Text(t("loans.options.view_payment_history"), color = TextPrimary) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.List,
                                contentDescription = null,
                                tint = TextSecondary
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onPaymentHistoryClick()
                        },
                        modifier = Modifier.testTag("btn_history_payment_history_loan_${loan.id}")
                    )
                }
            }
        }
    }
}
