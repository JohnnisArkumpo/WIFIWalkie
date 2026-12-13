package wifiwalkie.desktop.ui

import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Font
import java.awt.GridLayout
import javax.swing.BorderFactory
import javax.swing.JLabel
import javax.swing.JPanel

/** A narrow reference column of the letters and digits in International Morse. */
class MorseGuide : JPanel(BorderLayout(0, 6)) {
    init {
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createTitledBorder("Morse code"),
            BorderFactory.createEmptyBorder(2, 6, 6, 6),
        )
        val note = JLabel("<html>Short press: dot •<br>Long press: dash —</html>")
        note.font = note.font.deriveFont(Font.PLAIN, 12f)
        add(note, BorderLayout.NORTH)

        val codes = listOf(
            "A .-", "B -...", "C -.-.", "D -..", "E .", "F ..-.", "G --.", "H ....", "I ..",
            "J .---", "K -.-", "L .-..", "M --", "N -.", "O ---", "P .--.", "Q --.-", "R .-.",
            "S ...", "T -", "U ..-", "V ...-", "W .--", "X -..-", "Y -.--", "Z --..",
            "0 -----", "1 .----", "2 ..---", "3 ...--", "4 ....-", "5 .....", "6 -....", "7 --...", "8 ---..", "9 ----.",
        )
        val grid = JPanel(GridLayout(0, 2, 10, 2))
        val mono = Font(Font.MONOSPACED, Font.PLAIN, 14)
        for (code in codes) {
            grid.add(JLabel(code).apply { font = mono })
        }
        add(grid, BorderLayout.CENTER)
        preferredSize = Dimension(200, 0)
    }
}
