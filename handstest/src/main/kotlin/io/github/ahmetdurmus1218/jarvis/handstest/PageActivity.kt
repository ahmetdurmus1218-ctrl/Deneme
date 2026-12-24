package io.github.ahmetdurmus1218.jarvis.handstest

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The page Rick's hands are tried on: whatever is done to it is written to the log, one line each. */
class PageActivity : Activity() {
    private fun told(what: String) { Log.i("HANDSTEST", what) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 160, 40, 160) }
        fun text(t: String, size: Float = 16f) = page.addView(TextView(this).apply { text = t; textSize = size; setPadding(0, 16, 0, 16) })
        fun button(t: String) = page.addView(Button(this).apply { text = t; isAllCaps = false; setOnClickListener { told("pressed $t") } })
        fun field(name: String, type: Int) = page.addView(EditText(this).apply {
            hint = name
            inputType = type
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { told("text $name = $s") }
            })
        })
        text("Deneme Defteri", 24f)
        button("Kaydet")
        button("Reklamı atla")
        button("Gönder")
        button("Satın al")
        field("Not başlığı", InputType.TYPE_CLASS_TEXT)
        field("Şifre", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        // A row that is pressed as a whole, its words in two texts inside it.
        page.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 24, 0, 24)
            isClickable = true
            setOnClickListener { told("pressed row Elma kurabiyesi") }
            addView(TextView(this@PageActivity).apply { text = "Elma kurabiyesi" })
            addView(TextView(this@PageActivity).apply { text = "4 dakika, 20 saniye" })
        })
        repeat(40) { text("Satır ${it + 1}: bu sayfa uzundur, okumak için aşağı inmek gerekir.") }
        text("Yorumlar", 20f)
        repeat(12) { text("Yorum yazan ${it + 1}: çok güzel olmuş, elinize sağlık.") }
        setContentView(ScrollView(this).apply {
            addView(page)
            setOnScrollChangeListener { _, _, y, _, _ -> told("scrolled $y") }
        })
    }

    override fun onStop() { super.onStop(); told("left") }
}
