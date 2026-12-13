package wifiwalkie.desktop

import javax.swing.SwingUtilities
import javax.swing.text.AttributeSet
import javax.swing.text.DocumentFilter
import javax.swing.text.JTextComponent
import wifiwalkie.core.JoinCode

/**
 * Makes [field] behave like a verification-code box: only letters, capitalized,
 * at most nine, with the dashes put in as you type. Pasting a code with or
 * without dashes works the same. [onChange] runs after each change.
 */
class JoinCodeTyping(private val field: JTextComponent, private val onChange: () -> Unit) : DocumentFilter() {

    override fun insertString(fb: FilterBypass, offset: Int, text: String, attrs: AttributeSet?) =
        replace(fb, offset, 0, text, attrs)

    override fun remove(fb: FilterBypass, offset: Int, length: Int) =
        replace(fb, offset, length, "", null)

    override fun replace(fb: FilterBypass, offset: Int, length: Int, text: String?, attrs: AttributeSet?) {
        val current = fb.document.getText(0, fb.document.length)
        var edited = current.substring(0, offset) + (text ?: "") + current.substring(offset + length)
        // Backspacing over a dash means removing the letter before it.
        if (text.isNullOrEmpty() && length == 1 && current.getOrNull(offset) == '-') {
            edited = current.substring(0, offset - 1) + current.substring(offset + 1)
        }
        val formatted = JoinCode.formatTyped(JoinCode.lettersOf(edited))
        fb.replace(0, fb.document.length, formatted, attrs)
        SwingUtilities.invokeLater {
            field.caretPosition = field.document.length
            onChange()
        }
    }
}
