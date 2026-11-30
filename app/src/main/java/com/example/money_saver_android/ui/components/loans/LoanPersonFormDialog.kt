package com.example.money_saver_android.ui.components.loans

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.money_saver_android.i18n.t
import com.example.money_saver_android.ui.theme.BorderColor
import com.example.money_saver_android.ui.theme.FieldBackground
import com.example.money_saver_android.ui.theme.GreenAccent
import com.example.money_saver_android.ui.theme.TextPrimary
import com.example.money_saver_android.ui.theme.TextSecondary

@Composable
fun LoanPersonFormDialog(
    nameInput: String,
    isEditing: Boolean,
    errorMessage: String?,
    onNameChange: (String) -> Unit,
    onSaveClick: () -> Unit,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LoanFormDialog(
        title = t(if (isEditing) "loans.persons.edit_dialog_title" else "loans.persons.add_dialog_title"),
        errorMessage = errorMessage,
        confirmButtonText = t(if (isEditing) "loans.persons.edit_save_button" else "loans.persons.save_button"),
        dialogTestTag = "card_loan_person_dialog",
        closeButtonTestTag = "btn_close_person_dialog",
        errorTestTag = "text_person_dialog_error",
        confirmButtonTestTag = "btn_save_person_dialog",
        onConfirmClick = onSaveClick,
        onCloseClick = onCloseClick,
        modifier = modifier
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = t("loans.persons.name_label"),
                color = TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = nameInput,
                onValueChange = onNameChange,
                singleLine = true,
                placeholder = { Text(text = t("loans.persons.name_placeholder"), color = TextSecondary) },
                shape = RoundedCornerShape(12.dp),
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
                    .testTag("input_person_dialog_name")
            )
        }
    }
}
