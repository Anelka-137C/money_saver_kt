package com.example.money_saver_android.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.money_saver_android.data.Currency
import com.example.money_saver_android.data.defaultCurrencies
import com.example.money_saver_android.i18n.I18nManager
import com.example.money_saver_android.i18n.LocalI18nManager
import com.example.money_saver_android.i18n.t
import com.example.money_saver_android.ui.components.atom.DeleteRecordConfirmationDialog
import com.example.money_saver_android.ui.components.loans.AddLoanDialog
import com.example.money_saver_android.ui.components.loans.DeleteLoanConfirmationDialog
import com.example.money_saver_android.ui.components.loans.LoanCardItem
import com.example.money_saver_android.ui.components.loans.LoanHistoryCardItem
import com.example.money_saver_android.ui.components.loans.LoanPaymentHistorySheet
import com.example.money_saver_android.ui.components.loans.LoanPersonCardItem
import com.example.money_saver_android.ui.components.loans.LoanPersonFormDialog
import com.example.money_saver_android.ui.components.loans.LoanScheduleDialog
import com.example.money_saver_android.ui.components.loans.LoansSummaryCard
import com.example.money_saver_android.ui.components.loans.LoansSummaryVariant
import com.example.money_saver_android.ui.components.loans.LoansTabSelector
import com.example.money_saver_android.ui.components.loans.RecordLoanPaymentDialog
import com.example.money_saver_android.ui.theme.BorderColor
import com.example.money_saver_android.ui.theme.CardBackground
import com.example.money_saver_android.ui.theme.DarkBackground
import com.example.money_saver_android.ui.theme.ErrorRed
import com.example.money_saver_android.ui.theme.FieldBackground
import com.example.money_saver_android.ui.theme.GreenAccent
import com.example.money_saver_android.ui.theme.TextPrimary
import com.example.money_saver_android.ui.theme.TextSecondary
import com.example.money_saver_android.viewmodel.LoansTab
import com.example.money_saver_android.viewmodel.LoansViewModel

@Composable
fun LoansView(
    loansViewModel: LoansViewModel,
    i18nManager: I18nManager? = null,
    currency: Currency = defaultCurrencies.first(),
    modifier: Modifier = Modifier
) {
    val state by loansViewModel.uiState.collectAsState()
    val context = LocalContext.current
    val view = LocalView.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val activeI18n = i18nManager ?: LocalI18nManager.current
    var savedTabName by rememberSaveable { mutableStateOf(state.selectedTab.name) }
    val savedTab = LoansTab.entries.find { it.name == savedTabName } ?: LoansTab.PENDING
    var lastSyncedViewModel by remember { mutableStateOf<LoansViewModel?>(null) }

    LaunchedEffect(loansViewModel, state.selectedTab) {
        if (lastSyncedViewModel !== loansViewModel) {
            lastSyncedViewModel = loansViewModel
            if (state.selectedTab != savedTab) {
                loansViewModel.selectTab(savedTab)
            }
        } else if (state.selectedTab != savedTab) {
            savedTabName = state.selectedTab.name
        }
    }

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { messageKey ->
            Toast.makeText(context, activeI18n.t(messageKey), Toast.LENGTH_SHORT).show()
            loansViewModel.clearToastMessage()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBackground)
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .testTag("loans_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = t("loans.header.title"),
                color = TextPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(GreenAccent)
                    .clickable {
                        if (state.selectedTab == LoansTab.PERSONS) {
                            loansViewModel.openCreatePersonDialog()
                        } else {
                            loansViewModel.openCreateLoanDialog()
                        }
                    }
                    .testTag("btn_add_loan_top"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = t(
                        if (state.selectedTab == LoansTab.PERSONS) {
                            "loans.actions.register_person"
                        } else {
                            "loans.actions.register_loan"
                        }
                    ),
                    tint = Color.Black,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        LoansTabSelector(
            selectedTab = state.selectedTab,
            onTabSelected = { tab ->
                savedTabName = tab.name
                loansViewModel.selectTab(tab)
            }
        )

        if (state.selectedTab == LoansTab.HISTORY) {
            LoanPersonSearchField(
                value = state.historySearchQuery,
                onValueChange = loansViewModel::onHistorySearchQueryChange,
                onClearClick = loansViewModel::clearHistorySearch,
                placeholder = t("loans.history.search_placeholder"),
                inputTestTag = "input_loans_history_search",
                clearButtonTestTag = "btn_clear_loans_history_search"
            )
        }

        when (state.selectedTab) {
            LoansTab.PENDING -> {
                LoansSummaryCard(
                    primaryAmount = state.totalReceivable,
                    secondaryAmount = state.totalPaid,
                    currency = currency,
                    variant = LoansSummaryVariant.PENDING,
                    isSearchVisible = state.isPendingSearchVisible,
                    onToggleSearchClick = {
                        if (state.isPendingSearchVisible) {
                            hideKeyboard(context, view, keyboardController, focusManager)
                        }
                        loansViewModel.togglePendingSearch()
                    }
                )
            }
            LoansTab.HISTORY -> {
                LoansSummaryCard(
                    primaryAmount = state.historyTotalLent,
                    secondaryAmount = state.historyTotalPaid,
                    currency = currency,
                    variant = LoansSummaryVariant.HISTORY
                )
            }
            LoansTab.PERSONS -> {
                LoansSummaryCard(
                    primaryAmount = state.personsTotalLent,
                    secondaryAmount = state.personsTotalPending,
                    currency = currency,
                    variant = LoansSummaryVariant.PERSONS
                )
            }
        }

        if (state.selectedTab == LoansTab.PENDING && state.isPendingSearchVisible) {
            LoanPersonSearchField(
                value = state.pendingSearchQuery,
                onValueChange = loansViewModel::onPendingSearchQueryChange,
                onClearClick = loansViewModel::clearPendingSearch,
                placeholder = t("loans.pending.search_placeholder"),
                inputTestTag = "input_loans_pending_search",
                clearButtonTestTag = "btn_clear_loans_pending_search"
            )
        }

        val mainScreenError = state.errorMessage?.takeIf {
            !state.showLoanFormDialog && !state.showPersonFormDialog && state.historyLoanId == null
        }
        if (!mainScreenError.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ErrorRed.copy(alpha = 0.14f))
                    .border(1.dp, ErrorRed.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("banner_loans_error"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = mainScreenError,
                    color = ErrorRed,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = loansViewModel::clearErrorMessage,
                    modifier = Modifier
                        .size(24.dp)
                        .testTag("btn_dismiss_loans_error")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = ErrorRed,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        val sectionTitleKey = when (state.selectedTab) {
            LoansTab.PENDING -> "loans.section.pending_title"
            LoansTab.HISTORY -> "loans.section.history_title"
            LoansTab.PERSONS -> "loans.section.persons_title"
        }
        val sectionTitleTag = when (state.selectedTab) {
            LoansTab.PENDING -> "text_loans_pending_section_title"
            LoansTab.HISTORY -> "text_loans_history_section_title"
            LoansTab.PERSONS -> "text_loans_persons_section_title"
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = t(sectionTitleKey),
                color = TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag(sectionTitleTag)
            )
            when (state.selectedTab) {
                LoansTab.PENDING -> {
                    val countLabel = if (state.filteredActiveLoans.size == 1) {
                        t("loans.section.count_singular")
                    } else {
                        t("loans.section.count_plural")
                    }
                    Text(
                        text = "${state.filteredActiveLoans.size} $countLabel",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.testTag("text_loans_count")
                    )
                }
                LoansTab.HISTORY -> {
                    val recordLabel = if (state.filteredHistoryLoans.size == 1) {
                        t("loans.section.record_singular")
                    } else {
                        t("loans.section.record_plural")
                    }
                    Text(
                        text = "${state.filteredHistoryLoans.size} $recordLabel",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.testTag("text_loans_history_count")
                    )
                }
                LoansTab.PERSONS -> {
                    val personLabel = if (state.personSummaries.size == 1) {
                        t("loans.section.person_singular")
                    } else {
                        t("loans.section.person_plural")
                    }
                    Text(
                        text = "${state.personSummaries.size} $personLabel",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.testTag("text_loans_persons_count")
                    )
                }
            }
        }

        val pendingScrollState = rememberScrollState()
        val historyScrollState = rememberScrollState()
        val personsScrollState = rememberScrollState()
        val listModifier = Modifier
            .fillMaxWidth()
            .weight(1f)

        when (state.selectedTab) {
            LoansTab.PENDING -> {
                Column(
                    modifier = listModifier
                        .verticalScroll(pendingScrollState)
                        .testTag("list_loans_pending"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (state.activeLoans.isEmpty()) {
                        val emptyKey = if (state.historyLoans.isNotEmpty()) {
                            "loans.empty.pending_message"
                        } else {
                            "loans.empty.message"
                        }
                        LoansEmptyCard(
                            message = t(emptyKey),
                            testTag = "text_loans_empty"
                        )
                    } else if (state.filteredActiveLoans.isEmpty()) {
                        LoansEmptyCard(
                            message = t("loans.empty.pending_search_message"),
                            testTag = "text_loans_pending_search_empty"
                        )
                    } else {
                        state.filteredActiveLoans.forEach { loan ->
                            LoanCardItem(
                                loan = loan,
                                currency = currency,
                                todayIso = state.todayIso,
                                onManageInstallmentsClick = { loansViewModel.openScheduleDialog(loan) },
                                onPaymentHistoryClick = { loansViewModel.openPaymentHistory(loan) },
                                onRegisterPaymentClick = { loansViewModel.openPaymentDialog(loan) },
                                onEditClick = {
                                    loansViewModel.startEditingLoan(loan)
                                },
                                onDeleteClick = { loansViewModel.requestDeleteLoan(loan) }
                            )
                        }
                    }
                }
            }
            LoansTab.HISTORY -> {
                Column(
                    modifier = listModifier
                        .verticalScroll(historyScrollState)
                        .testTag("list_loans_history"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (state.historyLoans.isEmpty()) {
                        LoansEmptyCard(
                            message = t("loans.empty.history_message"),
                            testTag = "text_loans_history_empty"
                        )
                    } else if (state.filteredHistoryLoans.isEmpty()) {
                        LoansEmptyCard(
                            message = t("loans.empty.history_search_message"),
                            testTag = "text_loans_history_search_empty"
                        )
                    } else {
                        state.filteredHistoryLoans.forEach { loan ->
                            LoanHistoryCardItem(
                                loan = loan,
                                currency = currency,
                                onReactivateClick = { loansViewModel.reactivateLoan(loan) },
                                onPaymentHistoryClick = { loansViewModel.openPaymentHistory(loan) }
                            )
                        }
                    }
                }
            }
            LoansTab.PERSONS -> {
                Column(
                    modifier = listModifier
                        .verticalScroll(personsScrollState)
                        .testTag("list_loans_persons"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (state.personSummaries.isEmpty()) {
                        LoansEmptyCard(
                            message = t("loans.empty.persons_message"),
                            testTag = "text_loans_persons_empty"
                        )
                    } else {
                        state.personSummaries.forEach { summary ->
                            LoanPersonCardItem(
                                summary = summary,
                                currency = currency,
                                onRenameClick = { loansViewModel.openEditPersonDialog(summary.person) },
                                onDeleteClick = { loansViewModel.requestDeletePerson(summary) }
                            )
                        }
                    }
                }
            }
        }

        if (state.selectedTab == LoansTab.PENDING) {
            OutlinedButton(
                onClick = {
                    loansViewModel.openCreateLoanDialog()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("btn_add_loan_bottom"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, GreenAccent)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    tint = GreenAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = t("loans.actions.register_loan"),
                    color = GreenAccent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else if (state.selectedTab == LoansTab.PERSONS) {
            OutlinedButton(
                onClick = {
                    loansViewModel.openCreatePersonDialog()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("btn_add_person_bottom"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, GreenAccent)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    tint = GreenAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = t("loans.actions.register_person"),
                    color = GreenAccent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    if (state.showLoanFormDialog) {
        val isEditing = state.editingLoanId != null
        AddLoanDialog(
            personName = state.personNameInput,
            amountLent = state.amountLentInput,
            amountToReceive = state.amountToReceiveInput,
            note = state.noteInput,
            selectedSavingCategory = state.selectedSavingCategory,
            savingsBalances = if (isEditing) state.editSavingsBalances else state.savingsBalances,
            availablePersons = state.persons,
            selectedPersonId = state.selectedPersonId,
            creationPaymentMode = state.creationPaymentMode,
            singleDueDateInput = state.creationSingleDueDateInput,
            todayIso = state.todayIso,
            errorMessage = state.errorMessage,
            showDiscardConfirmation = isEditing && state.showDiscardEditLoanDialog,
            currency = currency,
            onPersonNameChange = loansViewModel::onPersonNameChange,
            onPersonSelected = loansViewModel::onPersonSelected,
            onAmountLentChange = loansViewModel::onAmountLentChange,
            onAmountToReceiveChange = loansViewModel::onAmountToReceiveChange,
            onNoteChange = loansViewModel::onNoteChange,
            onSavingCategorySelected = loansViewModel::onSavingCategorySelected,
            onCreationPaymentModeSelected = loansViewModel::onCreationPaymentModeSelected,
            onSingleDueDateChange = loansViewModel::onCreationSingleDueDateChange,
            onSaveClick = {
                hideKeyboard(context, view, keyboardController, focusManager)
                loansViewModel.saveLoan()
            },
            onCloseClick = {
                if (isEditing) {
                    loansViewModel.requestCloseEditLoanDialog()
                } else {
                    loansViewModel.resetForm()
                }
            },
            onConfirmDiscardChanges = {
                loansViewModel.resetForm()
            },
            onDismissDiscardChanges = loansViewModel::dismissDiscardEditLoanDialog,
            isEditing = isEditing
        )
    }

    state.loanToDelete?.let { loanToDelete ->
        DeleteLoanConfirmationDialog(
            loan = loanToDelete,
            onConfirm = loansViewModel::confirmDeleteLoan,
            onDismiss = loansViewModel::dismissDeleteLoan,
            currency = currency
        )
    }

    state.editingScheduleLoan?.let { editingLoan ->
        LoanScheduleDialog(
            loan = editingLoan,
            installments = state.scheduleInstallments,
            editingDraftId = state.editingScheduleInstallmentDraftId,
            dateInput = state.scheduleDateInput,
            amountInput = state.scheduleAmountInput,
            todayIso = state.todayIso,
            errorMessage = state.scheduleErrorMessage,
            showDiscardConfirmation = state.showDiscardScheduleChangesDialog,
            currency = currency,
            onDateChange = loansViewModel::onScheduleDateChange,
            onAmountChange = loansViewModel::onScheduleAmountChange,
            onAddInstallment = {
                hideKeyboard(context, view, keyboardController, focusManager)
                loansViewModel.addScheduleInstallment()
            },
            onEditInstallment = loansViewModel::startEditingScheduleInstallment,
            onCancelEditInstallment = loansViewModel::cancelEditingScheduleInstallment,
            onRemoveInstallment = loansViewModel::removeScheduleInstallment,
            onSaveClick = {
                hideKeyboard(context, view, keyboardController, focusManager)
                loansViewModel.saveLoanSchedule()
            },
            onCloseClick = loansViewModel::requestCloseScheduleDialog,
            onConfirmDiscardChanges = loansViewModel::closeScheduleDialog,
            onDismissDiscardChanges = loansViewModel::dismissDiscardScheduleChangesDialog
        )
    }

    state.payingLoan?.let { payingLoan ->
        RecordLoanPaymentDialog(
            loan = payingLoan,
            amountInput = state.paymentAmountInput,
            dateTimeInput = state.paymentDateTimeInput,
            selectedSavingCategory = state.paymentSavingCategoryInput,
            savingCategories = state.savingCategories,
            savingsBalances = state.savingsBalances,
            selectedTargetInstallmentId = state.paymentTargetInstallmentId,
            defineNewDateOnNoSchedule = state.paymentDefineNewDateOnNoSchedule,
            newDueDateInput = state.paymentNewDueDateInput,
            partialScheduleAction = state.partialScheduleAction,
            extraInstallmentDateInput = state.paymentExtraInstallmentDateInput,
            extraInstallmentAmountInput = state.paymentExtraInstallmentAmountInput,
            adjustedNextAmountInput = state.paymentAdjustedNextAmountInput,
            adjustedRemainderDateInput = state.paymentAdjustedRemainderDateInput,
            todayIso = state.todayIso,
            errorMessage = state.paymentErrorMessage,
            currency = currency,
            onAmountChange = loansViewModel::onPaymentAmountChange,
            onFullAmountClick = loansViewModel::onPaymentFullAmountClick,
            onDateTimeChange = loansViewModel::onPaymentDateTimeChange,
            onSavingCategorySelected = loansViewModel::onPaymentSavingCategorySelected,
            onTargetInstallmentSelected = loansViewModel::onPaymentTargetInstallmentSelected,
            onDefineNewDateToggle = loansViewModel::onPaymentDefineNewDateToggle,
            onNewDueDateChange = loansViewModel::onPaymentNewDueDateChange,
            onPartialScheduleActionSelected = loansViewModel::onPartialScheduleActionSelected,
            onExtraInstallmentDateChange = loansViewModel::onPaymentExtraInstallmentDateChange,
            onExtraInstallmentAmountChange = loansViewModel::onPaymentExtraInstallmentAmountChange,
            onAdjustedNextAmountChange = loansViewModel::onPaymentAdjustedNextAmountChange,
            onAdjustedRemainderDateChange = loansViewModel::onPaymentAdjustedRemainderDateChange,
            onSaveClick = {
                hideKeyboard(context, view, keyboardController, focusManager)
                loansViewModel.saveLoanPayment()
            },
            onCloseClick = loansViewModel::closePaymentDialog,
            isEditing = state.editingPaymentId != null
        )
    }

    val historyLoan = state.historyLoanId?.let { id -> state.loans.find { it.id == id } }
    if (historyLoan != null) {
        LoanPaymentHistorySheet(
            loan = historyLoan,
            currency = currency,
            todayIso = state.todayIso,
            errorMessage = state.paymentErrorMessage,
            onEditPaymentClick = { payment ->
                loansViewModel.closePaymentHistory()
                loansViewModel.openEditPaymentDialog(historyLoan, payment)
            },
            onDeletePaymentClick = { payment ->
                loansViewModel.requestDeleteLoanPayment(historyLoan, payment)
            },
            onRegisterNewPaymentClick = {
                loansViewModel.closePaymentHistory()
                loansViewModel.openPaymentDialog(historyLoan)
            },
            onDismiss = loansViewModel::closePaymentHistory
        )
    }

    if (state.paymentToDelete != null) {
        DeleteRecordConfirmationDialog(
            onConfirm = loansViewModel::confirmDeleteLoanPayment,
            onDismiss = loansViewModel::dismissDeleteLoanPayment,
            dialogTestTag = "dialog_delete_loan_payment",
            confirmButtonTestTag = "btn_confirm_delete_loan_payment",
            cancelButtonTestTag = "btn_cancel_delete_loan_payment"
        )
    }

    if (state.showPersonFormDialog) {
        LoanPersonFormDialog(
            nameInput = state.personDialogNameInput,
            isEditing = state.editingPerson != null,
            errorMessage = state.personDialogErrorMessage,
            onNameChange = loansViewModel::onPersonDialogNameChange,
            onSaveClick = {
                hideKeyboard(context, view, keyboardController, focusManager)
                loansViewModel.savePerson()
            },
            onCloseClick = loansViewModel::closePersonDialog
        )
    }

    if (state.personToDelete != null) {
        DeleteRecordConfirmationDialog(
            onConfirm = loansViewModel::confirmDeletePerson,
            onDismiss = loansViewModel::dismissDeletePerson,
            dialogTestTag = "dialog_delete_loan_person",
            confirmButtonTestTag = "btn_confirm_delete_loan_person",
            cancelButtonTestTag = "btn_cancel_delete_loan_person"
        )
    }
}

@Composable
private fun LoanPersonSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClearClick: () -> Unit,
    placeholder: String,
    inputTestTag: String,
    clearButtonTestTag: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        placeholder = {
            Text(
                text = placeholder,
                color = TextSecondary,
                fontSize = 14.sp
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(18.dp)
            )
        },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(
                    onClick = onClearClick,
                    modifier = Modifier
                        .size(28.dp)
                        .testTag(clearButtonTestTag)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        },
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            focusedContainerColor = FieldBackground,
            unfocusedContainerColor = FieldBackground,
            focusedBorderColor = GreenAccent,
            unfocusedBorderColor = BorderColor
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(inputTestTag)
    )
}

@Composable
private fun LoansEmptyCard(
    message: String,
    testTag: String
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardBackground)
            .border(1.dp, BorderColor, RoundedCornerShape(16.dp))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            color = TextSecondary,
            fontSize = 14.sp,
            modifier = Modifier.testTag(testTag)
        )
    }
}
