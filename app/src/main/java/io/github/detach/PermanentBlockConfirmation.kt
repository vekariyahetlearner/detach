package io.github.detach

import android.app.Activity
import android.app.AlertDialog
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView

internal object PermanentBlockConfirmation {
    fun create(activity: Activity, apps: List<String>, confirm: () -> Boolean): AlertDialog {
        val ui = Ui(activity)
        val phrase = "BLOCK"
        val prompt = ui.note("This cannot be undone inside Detach. Type $phrase to confirm.").apply {
            id = View.generateViewId()
        }
        val field = ui.styleInputBox(EditText(activity)).apply {
            id = View.generateViewId()
            hint = "Type $phrase"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        prompt.labelFor = field.id
        val appBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.shape(ui.fieldSurface, ui.cardBorder, 10)
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            addView(ui.text(apps.joinToString("\n"), strong = true))
        }
        val content = ScrollView(activity).apply {
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(ui.dp(22), ui.dp(8), ui.dp(22), 0)
                addView(appBox)
                addView(ui.space(12))
                addView(prompt)
                addView(ui.space(8))
                addView(field)
            })
        }
        return AlertDialog.Builder(activity)
            .setTitle("Review permanent blocks")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Block permanently", null)
            .create()
            .apply {
                setOnShowListener {
                    ui.style(this)
                    val button = getButton(AlertDialog.BUTTON_POSITIVE)
                    button.isEnabled = false
                    field.addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
                        override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {
                            button.isEnabled = text?.toString() == phrase
                        }
                        override fun afterTextChanged(text: Editable?) = Unit
                    })
                    button.setOnClickListener {
                        if (field.text.toString() == phrase && confirm()) dismiss()
                    }
                }
            }
    }
}
