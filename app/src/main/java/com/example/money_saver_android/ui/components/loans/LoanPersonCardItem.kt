package com.example.money_saver_android.ui.components.loans

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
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
import com.example.money_saver_android.domain.model.LoanPersonSummary
import com.example.money_saver_android.i18n.t
import com.example.money_saver_android.ui.theme.BorderColor
import com.example.money_saver_android.ui.theme.CardBackground
import com.example.money_saver_android.ui.theme.ErrorRed
import com.example.money_saver_android.ui.theme.GreenLight
import com.example.money_saver_android.ui.theme.TextPrimary
import com.example.money_saver_android.ui.theme.TextSecondary

@Composable
fun LoanPersonCardItem(
    summary: LoanPersonSummary,
    currency: Currency,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val person = summary.person
    val subtitle = if (summary.totalLoansCount == 0) {
        t("loans.persons.no_loans")
    } else {
        val loansWord = if (summary.totalLoansCount == 1) {
            t("loans.section.count_singular")
        } else {
            t("loans.section.count_plural")
        }
        val activeWord = if (summary.activeLoansCount == 1) {
            t("loans.persons.active_singular")
        } else {
            t("loans.persons.active_plural")
        }
        String.format(
            t("loans.persons.loans_summary"),
            summary.totalLoansCount,
            loansWord,
            summary.activeLoansCount,
            activeWord
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("loan_person_card_${person.id}"),
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, BorderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LoanPersonAvatar(personName = person.name)

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = person.name,
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box {
                    var menuExpanded by remember { mutableStateOf(false) }
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("btn_options_person_${person.id}")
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
                            text = { Text(t("loans.persons.rename_option"), color = TextPrimary) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = null,
                                    tint = TextSecondary
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onRenameClick()
                            },
                            modifier = Modifier.testTag("btn_edit_person_${person.id}")
                        )
                        DropdownMenuItem(
                            text = { Text(t("loans.persons.delete_option"), color = ErrorRed) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = null,
                                    tint = ErrorRed
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDeleteClick()
                            },
                            modifier = Modifier.testTag("btn_delete_person_${person.id}")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LoanMetricColumn(
                    label = t("loans.summary.total_lent"),
                    value = CurrencyFormatter.format(summary.totalLent, currency),
                    labelColor = TextSecondary,
                    valueColor = TextPrimary,
                    valueTestTag = "loan_person_lent_${person.id}",
                    modifier = Modifier.weight(1f)
                )
                MetricDivider()
                LoanMetricColumn(
                    label = t("loans.card.paid"),
                    value = CurrencyFormatter.format(summary.totalPaid, currency),
                    labelColor = TextSecondary,
                    valueColor = GreenLight,
                    valueTestTag = "loan_person_paid_${person.id}",
                    modifier = Modifier.weight(1f)
                )
                MetricDivider()
                LoanMetricColumn(
                    label = t("loans.card.pending"),
                    value = CurrencyFormatter.format(summary.totalPending, currency),
                    labelColor = TextSecondary,
                    valueColor = if (summary.totalPending > 0.0) TextPrimary else TextSecondary,
                    valueTestTag = "loan_person_pending_${person.id}",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
