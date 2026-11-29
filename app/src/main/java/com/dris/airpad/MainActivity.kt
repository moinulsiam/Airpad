package com.dris.airpad

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Toast
import android.widget.TextView

@SuppressLint("ClickableViewAccessibility")
class MainActivity : Activity() {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val NORMAL = 0xFF37474F.toInt()
    private val ACTIVE = 0xFF1565C0.toInt()

    private lateinit var link: WifiLink
    private lateinit var ir: IrRemote
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var status: TextView
    private lateinit var content: FrameLayout
    private lateinit var tabPad: View
    private lateinit var tabKeys: View
    private lateinit var tabTv: View
    private lateinit var tabFiles: View
    private lateinit var fileStatus: TextView
    private lateinit var fileLog: TextView
    private lateinit var transfer: FileTransfer
    private val logBuf = ArrayList<String>()
    private lateinit var edit: EditText

    private var modMask = 0
    private val modBtns = HashMap<Int, Button>()
    private val tabBtns = ArrayList<Button>()
    private lateinit var lg: LgTv
    private lateinit var tvStatus: TextView
    private lateinit var tvEdit: EditText
    private lateinit var remoteTop: View
    private lateinit var typingTop: View
    private lateinit var numpad: View
    private val tvModeBtns = ArrayList<Button>()
    private var tvLive = true
    private var tvSuppress = false
    private val syncRunner = Runnable { lg.setText(tvEdit.text.toString()) }
    private var prev = ""
    private var suppress = false
    private var live = true

    private val ticker = object : Runnable {
        override fun run() {
            link.tick()
            ui.postDelayed(this, 2000)
        }
    }

    // ------------------------------------------------------------ lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        link = WifiLink(this) { text, ok ->
            ui.post {
                status.text = text
                status.background = round(if (ok) 0xFF2E7D32.toInt() else 0xFFB71C1C.toInt())
            }
        }
        transfer = FileTransfer(this, link) { msg, progress ->
            ui.post {
                if (progress) {
                    fileStatus.text = msg
                } else {
                    addLog(msg)
                }
            }
        }
        link.onPending = { transfer.pull() }
        lg = LgTv(this) { text, ok ->
            ui.post {
                tvStatus.text = text
                tvStatus.background = round(if (ok) 0xFF2E7D32.toInt() else 0xFF5D4037.toInt())
            }
        }
        ir = IrRemote(this)
        buildUi()
        link.start()
        handleShare(intent)
        ui.postDelayed(ticker, 800)
        if (link.pin.isEmpty()) ui.post { settings() }
    }

    override fun onDestroy() {
        ui.removeCallbacks(ticker)
        link.stop()
        lg.close()
        super.onDestroy()
    }

    // ------------------------------------------------------------ helpers
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun round(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(10).toFloat()
    }

    private fun btn(label: String, act: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        textSize = 14f
        background = round(NORMAL)
        setPadding(0, 0, 0, 0)
        setOnClickListener { act() }
    }

    private fun rowOf(vararg v: View, h: Int = 52): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        for (x in v) {
            addView(x, LinearLayout.LayoutParams(0, dp(h), 1f).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
    }

    private fun spacer(): View = View(this)

    // ------------------------------------------------------------ UI
    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF121212.toInt())
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        status = TextView(this).apply {
            text = "Starting..."
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = round(0xFFB71C1C.toInt())
        }
        root.addView(status, LinearLayout.LayoutParams(MATCH, WRAP))

        root.addView(rowOf(
            btn("PIN / IP") { settings() },
            btn("Find PC") { link.findPc() }
        ))
        tabBtns.clear()
        val tabNames = listOf("Touchpad", "Keyboard", "TV", "Files")
        for ((idx, name) in tabNames.withIndex()) {
            tabBtns.add(btn(name) { show(idx) })
        }
        root.addView(rowOf(*tabBtns.toTypedArray()))

        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))

        tabPad = buildPad()
        tabKeys = buildKeys()
        tabTv = buildTv()
        tabFiles = buildFiles()
        content.addView(tabPad, FrameLayout.LayoutParams(MATCH, MATCH))
        content.addView(tabKeys, FrameLayout.LayoutParams(MATCH, MATCH))
        content.addView(tabTv, FrameLayout.LayoutParams(MATCH, MATCH))
        content.addView(tabFiles, FrameLayout.LayoutParams(MATCH, MATCH))
        show(0)
        setContentView(root)
    }

    private fun show(i: Int) {
        for ((idx, b) in tabBtns.withIndex()) {
            val on = idx == i
            b.background = round(if (on) ACTIVE else NORMAL)
            b.setTextColor(if (on) Color.WHITE else 0xFF90A4AE.toInt())
            b.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
        tabPad.visibility = if (i == 0) View.VISIBLE else View.GONE
        tabKeys.visibility = if (i == 1) View.VISIBLE else View.GONE
        tabTv.visibility = if (i == 2) View.VISIBLE else View.GONE
        tabFiles.visibility = if (i == 3) View.VISIBLE else View.GONE
        if (i != 1) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(content.windowToken, 0)
        }
    }

    private fun settings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
        }
        val pinE = EditText(this).apply {
            hint = "PIN (shown on the PC window)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(link.pin)
        }
        val ipE = EditText(this).apply {
            hint = "PC IP (leave empty = auto find)"
            setText(link.host)
        }
        box.addView(pinE)
        box.addView(ipE)
        AlertDialog.Builder(this)
            .setTitle("PC connection")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                link.setConfig(pinE.text.toString(), ipE.text.toString())
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------ touchpad tab
    private fun fmt(v: Float) = String.format(java.util.Locale.US, "%.1f", v)

    private fun buildPad(): View {
        val prefs = getSharedPreferences("airpad", Context.MODE_PRIVATE)
        val pad = TouchPad(this, link)
        pad.speed = prefs.getFloat("speed", 1.3f)

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val speedLbl = TextView(this).apply {
            text = "Speed " + fmt(pad.speed)
            setTextColor(Color.WHITE)
            setPadding(dp(6), 0, dp(10), 0)
        }
        val bar = SeekBar(this).apply {
            max = 40
            progress = (pad.speed * 10).toInt().coerceIn(3, 40)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    pad.speed = maxOf(3, p) / 10f
                    speedLbl.text = "Speed " + fmt(pad.speed)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}

                override fun onStopTrackingTouch(sb: SeekBar?) {
                    prefs.edit().putFloat("speed", pad.speed).apply()
                }
            })
        }
        val speedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(speedLbl, LinearLayout.LayoutParams(WRAP, WRAP))
            addView(bar, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        col.addView(speedRow, LinearLayout.LayoutParams(MATCH, WRAP))

        val strip = ScrollStrip(this, link, prefs)
        val padRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pad, LinearLayout.LayoutParams(0, MATCH, 1f).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
            addView(strip, LinearLayout.LayoutParams(dp(56), MATCH).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        col.addView(padRow, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val defs = listOf(Triple("Left", 1, 2f), Triple("Middle", 4, 1f), Triple("Right", 2, 2f))
        for ((label, mask, w) in defs) {
            val b = Button(this).apply {
                text = label
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = round(NORMAL)
                setOnTouchListener { v, e ->
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            link.mouseButton(mask, true)
                            v.alpha = 0.6f
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            link.mouseButton(mask, false)
                            v.alpha = 1f
                        }
                    }
                    true
                }
            }
            r.addView(b, LinearLayout.LayoutParams(0, dp(84), w).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        col.addView(r, LinearLayout.LayoutParams(MATCH, WRAP))
        return col
    }

    // ------------------------------------------------------------ keyboard tab
    private fun clearMods() {
        modMask = 0
        for (b in modBtns.values) b.background = round(NORMAL)
    }

    /** vk = Windows virtual-key code */
    private fun press(vk: Int, extra: Int = 0) {
        link.key(vk, modMask or extra)
        clearMods()
    }

    private fun sendTyped(s: String) {
        val sb = StringBuilder()
        for (c in s) {
            if (modMask != 0 && c.code < 128 && c.isLetterOrDigit()) {
                if (sb.isNotEmpty()) {
                    link.text(sb.toString())
                    sb.setLength(0)
                }
                link.key(c.uppercaseChar().code, modMask)
                clearMods()
            } else {
                sb.append(c)
            }
        }
        if (sb.isNotEmpty()) link.text(sb.toString())
    }

    private fun clearField() {
        suppress = true
        edit.setText("")
        prev = ""
        suppress = false
    }

    private fun doSend() {
        if (live) {
            Toast.makeText(this, "Turn Live typing OFF to use Send", Toast.LENGTH_SHORT).show()
            return
        }
        val t = edit.text.toString()
        if (t.isNotEmpty()) {
            sendTyped(t)
            clearField()
        }
    }

    private fun k(label: String, vk: Int, mod: Int = 0): Button = btn(label) { press(vk, mod) }

    private fun modBtn(label: String, bit: Int): Button {
        val b = btn(label) {}
        b.setOnClickListener {
            modMask = modMask xor bit
            b.background = round(if ((modMask and bit) != 0) ACTIVE else NORMAL)
        }
        modBtns[bit] = b
        return b
    }

    private fun buildKeys(): View {
        val sv = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        edit = EditText(this).apply {
            hint = "Tap here and type (voice typing: turn Live OFF, then Send)"
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF90A4AE.toInt())
            minLines = 3
            maxLines = 6
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_NONE
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (suppress) return
                    val now = s?.toString() ?: ""
                    if (!live) {
                        prev = now
                        return
                    }
                    var p = 0
                    val m = minOf(prev.length, now.length)
                    while (p < m && prev[p] == now[p]) p++
                    repeat(prev.length - p) { press(0x08) }
                    sendTyped(now.substring(p))
                    prev = now
                    if (now.length > 400) clearField()
                }
            })
            setOnEditorActionListener { _, _, _ ->
                if (live) {
                    press(0x0D)
                    true
                } else false
            }
            setOnKeyListener { _, code, ev ->
                if (live && ev.action == KeyEvent.ACTION_DOWN) {
                    if (code == KeyEvent.KEYCODE_DEL && text.isEmpty()) {
                        press(0x08); true
                    } else if (code == KeyEvent.KEYCODE_ENTER) {
                        press(0x0D); true
                    } else false
                } else false
            }
        }
        col.addView(edit, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        })

        val liveBtn = btn("Live: ON") {}
        liveBtn.setOnClickListener {
            live = !live
            liveBtn.text = if (live) "Live: ON" else "Live: OFF"
            clearField()
        }
        col.addView(rowOf(liveBtn, btn("Send ▶") { doSend() }, btn("Clear") { clearField() }))

        col.addView(rowOf(k("Esc", 0x1B), k("Tab", 0x09), k("Enter", 0x0D), k("Bksp", 0x08)))
        col.addView(rowOf(modBtn("Ctrl", 1), modBtn("Alt", 4), modBtn("Shift", 2), modBtn("Win", 8)))
        col.addView(rowOf(k("Home", 0x24), k("End", 0x23), k("PgUp", 0x21), k("PgDn", 0x22)))
        col.addView(rowOf(k("←", 0x25), k("↑", 0x26), k("↓", 0x28), k("→", 0x27)))
        col.addView(rowOf(k("Del", 0x2E), k("Space", 0x20), btn("Start") { link.key(0x5B, 0) }, k("Alt+Tab", 0x09, 4)))
        col.addView(rowOf(k("Copy", 0x43, 1), k("Paste", 0x56, 1), k("Cut", 0x58, 1), k("All", 0x41, 1)))
        col.addView(rowOf(k("Undo", 0x5A, 1), k("Save", 0x53, 1), k("F5", 0x74), k("Alt+F4", 0x73, 4)))
        col.addView(rowOf(k("Vol −", 0xAE), k("Vol +", 0xAF), k("Mute", 0xAD), k("Play", 0xB3)))

        sv.addView(col, ViewGroup.LayoutParams(MATCH, WRAP))
        return sv
    }

    // ------------------------------------------------------------ files tab
    private fun buildFiles(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        col.addView(rowOf(
            btn("Send files to PC") { pickFiles() },
            btn("Get files from PC") { transfer.pull() }
        ))
        col.addView(TextView(this).apply {
            text = "Phone → PC: tap 'Send files to PC' (or use Share → AirPad in any app). " +
                "Saved on the PC in Downloads\\AirPad.\n" +
                "PC → phone: press 'Send file to phone' in the PC server window. " +
                "Files arrive automatically and are saved in Downloads/AirPad on the phone."
            setTextColor(0xFF90A4AE.toInt())
            setPadding(dp(6), dp(6), dp(6), dp(6))
        })
        fileStatus = TextView(this).apply {
            setTextColor(0xFFFFAB00.toInt())
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        col.addView(fileStatus)
        fileLog = TextView(this).apply {
            setTextColor(Color.WHITE)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val sv = ScrollView(this)
        sv.addView(fileLog)
        col.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return col
    }

    private fun addLog(m: String) {
        logBuf.add(0, m)
        if (logBuf.size > 30) logBuf.removeAt(logBuf.size - 1)
        fileLog.text = logBuf.joinToString("\n")
    }

    private fun pickFiles() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        startActivityForResult(i, 77)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 77 && resultCode == RESULT_OK && data != null) {
            val uris = ArrayList<Uri>()
            val cd = data.clipData
            if (cd != null) {
                for (i in 0 until cd.itemCount) uris.add(cd.getItemAt(i).uri)
            } else {
                val u = data.data
                if (u != null) uris.add(u)
            }
            if (uris.isNotEmpty()) transfer.sendUris(uris)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleShare(i: Intent?) {
        if (i == null) return
        val uris = ArrayList<Uri>()
        if (i.action == Intent.ACTION_SEND) {
            val u = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (u != null) uris.add(u)
        } else if (i.action == Intent.ACTION_SEND_MULTIPLE) {
            val l = i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            if (l != null) uris.addAll(l)
        }
        if (uris.isNotEmpty()) {
            i.action = null
            show(3)
            transfer.sendUris(uris)
        }
    }

    // ------------------------------------------------------------ TV remote tab (LG, IR)
    private fun t(label: String, cmd: Int, color: Int = NORMAL): Button {
        val b = btn(label) { ir.send(cmd) }
        b.background = round(color)
        return b
    }

    /** Press = send once; keep holding = repeat (for volume / channel). */
    private fun holdBtn(label: String, cmd: Int): Button {
        val b = Button(this)
        b.text = label
        b.textSize = 26f
        b.isAllCaps = false
        b.setTextColor(0xFF90CAF9.toInt())
        b.setBackgroundColor(Color.TRANSPARENT)
        var running = false
        val r = object : Runnable {
            override fun run() {
                if (running) {
                    ir.send(cmd)
                    ui.postDelayed(this, 170)
                }
            }
        }
        b.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    running = true
                    v.alpha = 0.5f
                    ir.send(cmd)
                    ui.postDelayed(r, 400)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    running = false
                    ui.removeCallbacks(r)
                    v.alpha = 1f
                }
            }
            true
        }
        return b
    }

    private fun rocker(title: String, plus: Int, minus: Int): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        box.background = GradientDrawable().apply {
            setColor(0xFF16293B.toInt())
            cornerRadius = dp(26).toFloat()
            setStroke(dp(1), 0xFF1565C0.toInt())
        }
        box.addView(holdBtn("+", plus), LinearLayout.LayoutParams(MATCH, 0, 1f))
        box.addView(TextView(this).apply {
            text = title
            textSize = 12f
            setTextColor(0xFF90CAF9.toInt())
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(holdBtn("−", minus), LinearLayout.LayoutParams(MATCH, 0, 1f))
        return box
    }

    private fun highlight(list: List<Button>, sel: Int) {
        for ((idx, b) in list.withIndex()) {
            val on = idx == sel
            b.background = round(if (on) ACTIVE else NORMAL)
            b.setTextColor(if (on) Color.WHITE else 0xFF90A4AE.toInt())
            b.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun setTvMode(i: Int) {
        remoteTop.visibility = if (i == 0) View.VISIBLE else View.GONE
        numpad.visibility = if (i == 0) View.VISIBLE else View.GONE
        typingTop.visibility = if (i == 1) View.VISIBLE else View.GONE
        highlight(tvModeBtns, i)
        if (i == 1) {
            lg.connect()
        } else if (content.windowToken != null) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(content.windowToken, 0)
        }
    }

    private fun tvEnter() {
        ui.removeCallbacks(syncRunner)
        if (tvLive) lg.setText(tvEdit.text.toString())
        lg.enter()
    }

    private fun tvDelete() {
        val e = tvEdit.text
        if (e.isNotEmpty()) {
            e.delete(e.length - 1, e.length)
        } else {
            lg.deleteChars(1)
        }
    }

    private fun tvSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
        }
        val ipE = EditText(this).apply {
            hint = "LG TV IP address"
            setText(lg.host)
        }
        val findBtn = Button(this).apply {
            text = "Find TV automatically"
            isAllCaps = false
        }
        findBtn.setOnClickListener {
            findBtn.text = "Searching..."
            lg.discover { list ->
                ui.post {
                    findBtn.text = "Find TV automatically"
                    if (list.isNotEmpty()) {
                        ipE.setText(list[0])
                    } else {
                        Toast.makeText(this, "No TV found. Type the IP shown in the TV's network settings.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        box.addView(ipE)
        box.addView(findBtn)
        AlertDialog.Builder(this)
            .setTitle("LG TV connection")
            .setMessage("Phone and TV must be on the same WiFi. The first time, accept the request that appears on the TV.")
            .setView(box)
            .setPositiveButton("Connect") { _, _ -> lg.setHost(ipE.text.toString()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun buildTyping(): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        tvStatus = TextView(this).apply {
            text = "TV not connected - tap here to set up"
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = round(0xFF5D4037.toInt())
            setOnClickListener { tvSettings() }
        }
        box.addView(tvStatus, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        })

        tvEdit = EditText(this).apply {
            hint = "Type here - it goes into the TV text box"
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF90A4AE.toInt())
            minLines = 3
            maxLines = 5
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (tvSuppress) return
                    val t = s?.toString() ?: ""
                    if (t.contains('\n')) {
                        val cleaned = t.replace("\n", "")
                        tvSuppress = true
                        setText(cleaned)
                        setSelection(cleaned.length)
                        tvSuppress = false
                        tvEnter()
                        return
                    }
                    if (tvLive) {
                        ui.removeCallbacks(syncRunner)
                        ui.postDelayed(syncRunner, 120)
                    }
                }
            })
        }
        box.addView(tvEdit, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        })

        val liveBtn = btn("Live: ON") {}
        liveBtn.setOnClickListener {
            tvLive = !tvLive
            liveBtn.text = if (tvLive) "Live: ON" else "Live: OFF"
        }
        box.addView(rowOf(
            liveBtn,
            btn("Send ▶") {
                ui.removeCallbacks(syncRunner)
                lg.setText(tvEdit.text.toString())
            },
            btn("Clear") { tvEdit.setText("") }
        ))
        box.addView(rowOf(
            btn("⌫ Delete") { tvDelete() },
            btn("↵ Enter / Search") { tvEnter() }
        ))
        return box
    }

    private fun buildTv(): View {
        val sv = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        if (!ir.available) {
            col.addView(TextView(this).apply {
                text = "No IR blaster found on this phone."
                setTextColor(0xFFFFAB00.toInt())
                setPadding(dp(6), dp(6), dp(6), dp(6))
            })
        }

        tvModeBtns.clear()
        tvModeBtns.add(btn("Remote") { setTvMode(0) })
        tvModeBtns.add(btn("Typing") { setTvMode(1) })
        col.addView(rowOf(*tvModeBtns.toTypedArray(), h = 44))

        remoteTop = rowOf(t("Mute", 0x09), t("Input", 0x0B), t("Power", 0x08, 0xFF7F1D1D.toInt()))
        typingTop = buildTyping()
        col.addView(remoteTop)
        col.addView(typingTop)

        val dpad = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(rowOf(spacer(), t("▲", 0x40), spacer(), h = 46))
            addView(rowOf(t("◀", 0x07), t("OK", 0x44, 0xFF455A64.toInt()), t("▶", 0x06), h = 46))
            addView(rowOf(spacer(), t("▼", 0x41), spacer(), h = 46))
        }
        val zone = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(30).toFloat()
                setStroke(dp(1), 0xFF1565C0.toInt(), dp(4).toFloat(), dp(3).toFloat())
            }
            addView(rocker("CH", 0x00, 0x01), LinearLayout.LayoutParams(0, MATCH, 1f).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
            addView(rocker("VOL", 0x02, 0x03), LinearLayout.LayoutParams(0, MATCH, 1f).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        mid.addView(dpad, LinearLayout.LayoutParams(0, WRAP, 1f))
        mid.addView(zone, LinearLayout.LayoutParams(dp(124), dp(184)).apply {
            setMargins(dp(3), dp(6), dp(3), dp(6))
        })
        col.addView(mid, LinearLayout.LayoutParams(MATCH, WRAP))

        col.addView(rowOf(t("Exit", 0x5B), t("Home", 0x7C), t("Back", 0x28)))

        val nums = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(rowOf(t("1", 0x11), t("2", 0x12), t("3", 0x13), h = 44))
            addView(rowOf(t("4", 0x14), t("5", 0x15), t("6", 0x16), h = 44))
            addView(rowOf(t("7", 0x17), t("8", 0x18), t("9", 0x19), h = 44))
            addView(rowOf(spacer(), t("0", 0x10), spacer(), h = 44))
        }
        numpad = nums
        col.addView(nums)

        sv.addView(col, ViewGroup.LayoutParams(MATCH, WRAP))
        setTvMode(0)
        return sv
    }
}
