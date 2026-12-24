package com.my.documents

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.media.ExifInterface
import android.util.LruCache
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.content.ClipData
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.view.MotionEvent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Base64
import android.view.DragEvent
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import java.util.Properties
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: File
    private lateinit var dir: File
    private var query = ""
    private var typeFilter: String? = null
    private var draggingTile: String? = null
    private var draggingFile: File? = null
    private var selectMode = false
    private val selected = LinkedHashSet<String>()
    private lateinit var bottomBar: LinearLayout
    private lateinit var addButton: View
    private var dark = false

    // 0 = приветствие, 1 = экран блокировки, 2 = главный экран
    private var screen = 0
    private var lastStop = 0L
    private var shareDialogShown = false
    private var items: List<File> = emptyList()

    private val pending = ArrayList<Uri>()
    private val BACKUP_MAGIC = "MDOCENC1".toByteArray(Charsets.US_ASCII)
    private var pendingText: String? = null
    private var pendingBackupFile: File? = null

    private val REQUEST_IMPORT_FILES = 1
    private val REQUEST_BACKUP_SAVE = 2
    private val REQUEST_BACKUP_OPEN = 3

    private var cSurface = 0
    private var cText = 0
    private var cSub = 0
    private var cPrimary = 0
    private var cOnPrimary = 0
    private var cBorder = 0
    private var cDialog = 0

    private lateinit var titleView: TextView
    private lateinit var backView: View
    private lateinit var listBox: LinearLayout
    private lateinit var searchBox: EditText

    private val prefs by lazy { getSharedPreferences("settings", Context.MODE_PRIVATE) }

    // ===================== Жизненный цикл =====================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initColors()

        root = File(filesDir, "docs").apply { mkdirs() }
        dir = root

        if (savedInstanceState == null) parseShare(intent)
        afterWelcome()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseShare(intent)
        if (screen == 2) handlePendingShare()
    }

    override fun onStop() {
        super.onStop()
        lastStop = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        if (screen == 2 && hasPassword() && lastStop > 0 &&
            SystemClock.elapsedRealtime() - lastStop > 30_000
        ) {
            showLock()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (screen == 2 && selectMode) {
            exitSelect()
            return
        }
        if (screen == 2 && ::searchBox.isInitialized) {
            if (query.isNotBlank()) {
                searchBox.setText("")
                searchBox.clearFocus()
                return
            }
            if (searchBox.hasFocus()) {
                searchBox.clearFocus()
                return
            }
        }
        if (screen == 2 && dir != root) {
            dir = dir.parentFile ?: root
            refresh()
            return
        }
        super.onBackPressed()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_IMPORT_FILES -> {
                if (resultCode == RESULT_OK && data != null) {
                    val uris = ArrayList<Uri>()
                    val cd = data.clipData
                    if (cd != null) {
                        for (k in 0 until cd.itemCount) uris.add(cd.getItemAt(k).uri)
                    } else {
                        data.data?.let { uris.add(it) }
                    }
                    importAll(uris, null, dir)
                }
            }
            REQUEST_BACKUP_SAVE -> {
                val source = pendingBackupFile
                pendingBackupFile = null
                if (resultCode == RESULT_OK && data?.data != null && source != null) {
                    val destination = data.data!!
                    Thread {
                        try {
                            contentResolver.openOutputStream(destination, "w")?.use { out ->
                                FileInputStream(source).use { input -> input.copyTo(out) }
                            } ?: throw Exception("Не удалось открыть выбранное место для сохранения")
                            runOnUiThread { toast("Резервная копия сохранена") }
                        } catch (e: Exception) {
                            runOnUiThread { toast("Ошибка сохранения: ${e.message ?: "неизвестная ошибка"}") }
                        } finally { source.delete() }
                    }.start()
                } else {
                    source?.delete()
                    toast("Сохранение отменено")
                }
            }
            REQUEST_BACKUP_OPEN -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) {
                    val name = getDisplayName(uri).orEmpty()
                    when {
                        name.endsWith(".mdbak", true) -> confirmProtectedRestore(uri)
                        name.endsWith(".mdbackup", true) -> restoreUnprotectedBackup(uri)
                        hasEncryptedBackupHeader(uri) -> confirmProtectedRestore(uri)
                        else -> toast("Выберите файл .mdbackup или .mdbak")
                    }
                }
            }
        }
    }

    // ===================== Тема и оформление =====================

    private fun initColors() {
        val mode = prefs.getInt("theme", 0)
        dark = when (mode) {
            1 -> false
            2 -> true
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
        if (dark) {
            cSurface = 0x1FFFFFFF            // современное полупрозрачное стекло
            cText = 0xFFF3F6FB.toInt(); cSub = 0xFF9FB0C7.toInt()
            cPrimary = 0xFF5CE1E6.toInt(); cOnPrimary = 0xFF062A33.toInt()
            cBorder = 0x2EFFFFFF
            cDialog = 0xF519202E.toInt()
        } else {
            cSurface = 0xD9FFFFFF.toInt()
            cText = 0xFF121A26.toInt(); cSub = 0xFF5A6B82.toInt()
            cPrimary = 0xFF1A6DFF.toInt(); cOnPrimary = 0xFFFFFFFF.toInt()
            cBorder = 0xFFE3ECF8.toInt()
            cDialog = 0xF7FFFFFF.toInt()
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.isNavigationBarContrastEnforced = false
        window.setBackgroundDrawable(bgDrawable())
        window.decorView.isForceDarkAllowed = false
        window.decorView.systemUiVisibility =
            if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    private fun bgDrawable(): GradientDrawable {
        val colors = if (dark) {
            intArrayOf(0xFF0A1120.toInt(), 0xFF121B31.toInt(), 0xFF0B232B.toInt())
        } else {
            intArrayOf(0xFFEAF2FF.toInt(), 0xFFF4F6FC.toInt(), 0xFFE6F6F2.toInt())
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors)
    }

    private fun a(c: Int, alpha: Int) = (c and 0x00FFFFFF) or (alpha shl 24)

    private fun rebuild() {
        when (screen) {
            1 -> showLock()
            2 -> showMain()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (prefs.getInt("theme", 0) == 0) {
            val old = dark
            initColors()
            if (dark != old) rebuild()
        }
    }

    private fun showThemeMenu() {
        val names = arrayOf("Как в системе", "Светлая", "Тёмная")
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Тема")
            .setSingleChoiceItems(names, prefs.getInt("theme", 0)) { d, i ->
                prefs.edit().putInt("theme", i).apply()
                d.dismiss()
                initColors()
                rebuild()
            }
            .showGlass()
    }

    private fun AlertDialog.Builder.showGlass(): AlertDialog {
        val d = create()
        d.show()
        d.window?.setBackgroundDrawable(rounded(cDialog, cBorder, 18))
        return d
    }

    // ===================== Приветствие =====================

    private fun afterWelcome() {
        if (screen != 0) return
        handler.removeCallbacksAndMessages(null)
        if (hasPassword()) showLock() else enterMain()
    }

    // ===================== Пароль и отпечаток =====================

    private fun hasPassword() = prefs.getString("hash", null) != null
    private fun bioEnabled() = prefs.getBoolean("bio", false)

    private fun hashPw(pw: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pw.toCharArray(), salt, 20000, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private fun lockType(): String = prefs.getString("ltype", "pass") ?: "pass"

    private fun savePassword(pw: String, type: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("hash", hashPw(pw, salt))
            .putString("ltype", type)
            .apply()
    }

    private fun checkPassword(pw: String): Boolean {
        val h = prefs.getString("hash", null) ?: return false
        val salt = Base64.decode(prefs.getString("salt", "") ?: "", Base64.NO_WRAP)
        val a = Base64.decode(hashPw(pw, salt), Base64.NO_WRAP)
        val b = Base64.decode(h, Base64.NO_WRAP)
        return MessageDigest.isEqual(a, b)
    }

    private fun clearPassword() {
        prefs.edit().remove("hash").remove("salt").putBoolean("bio", false).apply()
    }

    @Suppress("DEPRECATION")
    private fun bioAvailable(): Boolean = try {
        val bm = getSystemService(BiometricManager::class.java)
        bm != null && bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
    } catch (e: Exception) {
        false
    }

    private fun promptBio() {
        try {
            val bp = BiometricPrompt.Builder(this)
                .setTitle("My Documents")
                .setSubtitle("Подтвердите отпечаток пальца")
                .setNegativeButton("Пароль", mainExecutor, DialogInterface.OnClickListener { _, _ -> })
                .build()
            bp.authenticate(
                CancellationSignal(),
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        if (screen == 1) enterMain()
                    }
                }
            )
        } catch (e: Exception) {
        }
    }

    private fun showLock() {
        screen = 1
        val pin = lockType() == "pin"
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        box.addView(
            IconView(this, "lock", cPrimary),
            LinearLayout.LayoutParams(dp(52), dp(52)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )
        box.addView(centered(label("My Documents", 22f, cText, true)), lp(top = dp(12), bottom = dp(4)))
        box.addView(centered(label(if (pin) "Введите код доступа" else "Введите пароль", 15f, cSub)), lp())

        val input = passwordField(if (pin) "Код доступа" else "Пароль", pin).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            if (pin) {
                textSize = 24f
                letterSpacing = 0.3f
            }
            setTextColor(cText)
            setHintTextColor(cSub)
            background = rounded(cSurface, cBorder)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val err = centered(label("", 13f, 0xFFD13438.toInt())).apply { setPadding(0, dp(8), 0, 0) }
        val tryUnlock = {
            if (checkPassword(input.text.toString())) {
                enterMain()
            } else {
                err.text = if (pin) "Неверный код" else "Неверный пароль"
                input.setText("")
            }
        }
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) { tryUnlock(); true } else false
        }
        box.addView(input, lp(top = dp(20)))
        box.addView(err, lp())

        box.addView(
            centered(label("Войти", 16f, cOnPrimary, true)).apply {
                background = roundedRipple(a(cPrimary, 0xF2), null, 16, onPrimary = true)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                setOnClickListener { tryUnlock() }
                applyPressScale()
            },
            lp(top = dp(16))
        )

        val showBio = bioEnabled() && bioAvailable()
        if (showBio) {
            box.addView(
                centered(label("Войти по отпечатку", 16f, cPrimary, true)).apply {
                    background = roundedRipple(cSurface, cBorder, 16)
                    setPadding(dp(16), dp(14), dp(16), dp(14))
                    setOnClickListener { promptBio() }
                    applyPressScale()
                },
                lp(top = dp(10))
            )
        }
        setContentView(box)
        if (showBio) promptBio()
    }

    private fun showSecurityMenu() {
        val opts = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        val themeNames = arrayOf("как в системе", "светлая", "тёмная")
        opts.add("Тема: " + themeNames[prefs.getInt("theme", 0)])
        acts.add { showThemeMenu() }
        opts.add("Резервное копирование")
        acts.add { showBackupMenu() }
        opts.add("Добавить ярлык в шторку")
        acts.add { requestAddQuickTile() }
        if (!hasPassword()) {
            opts.add("Установить пароль или код")
            acts.add { chooseLockType { t -> askNewPassword(t) } }
        } else {
            opts.add("Изменить пароль или код")
            acts.add { askCurrentPassword { chooseLockType { t -> askNewPassword(t) } } }
            opts.add("Убрать защиту")
            acts.add {
                askCurrentPassword {
                    clearPassword()
                    toast("Защита убрана")
                }
            }
            if (bioAvailable()) {
                opts.add(if (bioEnabled()) "Отключить отпечаток" else "Включить отпечаток")
                acts.add {
                    prefs.edit().putBoolean("bio", !bioEnabled()).apply()
                    toast(if (bioEnabled()) "Отпечаток включён" else "Отпечаток отключён")
                }
            }
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Настройки")
            .setItems(opts.toTypedArray()) { _, i -> acts[i]() }
            .showGlass()
    }

    private fun requestAddQuickTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val sbm = getSystemService(StatusBarManager::class.java)
                val component = ComponentName(this, QuickLaunchTileService::class.java)
                val icon = Icon.createWithResource(this, R.drawable.ic_qs_documents)
                sbm?.requestAddTileService(
                    component,
                    getString(R.string.qs_tile_label),
                    icon,
                    mainExecutor
                ) { result ->
                    when (result) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                            toast("Ярлык добавлен в шторку")
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                            toast("Ярлык уже есть в шторке")
                        else ->
                            toast("Откройте шторку → Изменить → перетащите «Документы»")
                    }
                }
            } catch (_: Exception) {
                toast("Откройте шторку → Изменить → перетащите «Документы»")
            }
        } else {
            toast("Откройте шторку → Изменить → перетащите «Документы»")
        }
    }

    // ===================== Зашифрованная резервная копия ====================

    private fun showBackupMenu() {
        // Не используем setItems вместе с setMessage: в некоторых версиях AlertDialog
        // список действий скрывается, и пользователь видит только поясняющий текст.
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Резервное копирование")
            .setMessage("Резервная копия создаётся вручную. При сохранении можно выбрать папку и место хранения, а при восстановлении — выбрать файл из любой доступной папки.")
            .setPositiveButton("Создать копию") { _, _ -> startBackupExportPicker() }
            .setNeutralButton("Восстановить из копии") { _, _ -> startBackupImportPicker() }
            .setNegativeButton("Закрыть", null)
            .showGlass()
    }

    // Резервная копия создаётся только локально. Пользователь сам выбирает, шифровать ли её паролем.
    private fun startBackupExportPicker() {
        val protect = android.widget.CheckBox(this).apply {
            text = "Защитить резервную копию паролем"
            isChecked = false
            setTextColor(cText)
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        val backupOptions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(label("Можно сохранить обычную копию без пароля или зашифровать её. Без пароля файл сможет открыть любой, у кого будет к нему доступ.", 13f, cSub))
            addView(protect, lp(top = dp(12)))
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Создать резервную копию")
            .setView(backupOptions)
            .setPositiveButton("Продолжить") { _, _ ->
                if (protect.isChecked) {
                    passwordDialog("Защитить резервную копию", true) { password ->
                        createLocalBackup(password)
                    }
                } else {
                    createLocalBackup(null)
                }
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun createLocalBackup(password: CharArray?) {
        val progress = AlertDialog.Builder(this, dialogTheme())
            .setTitle("Создание резервной копии")
            .setMessage("Собираем документы${if (password != null) " и шифруем архив" else ""}. Пожалуйста, подождите…")
            .setCancelable(false)
            .create()
        progress.show()
        Thread {
            var tempZip: File? = null
            var outputFile: File? = null
            try {
                val zipFile = File(cacheDir, "backup_${System.currentTimeMillis()}.zip")
                tempZip = zipFile
                val extension = if (password != null) "mdbak" else "mdbackup"
                val backupFile = File(cacheDir, "MyDocuments_Backup_${backupTimestamp()}.$extension")
                outputFile = backupFile
                createBackupZip(zipFile)
                if (password != null) {
                    FileOutputStream(backupFile).use { output -> encryptBackup(zipFile, output, password) }
                } else {
                    FileInputStream(zipFile).use { input -> FileOutputStream(backupFile).use { input.copyTo(it) } }
                }
                if (!backupFile.exists() || backupFile.length() <= 0L) throw Exception("Получился пустой файл резервной копии")
                val readyFile = backupFile
                runOnUiThread {
                    progress.dismiss()
                    pendingBackupFile = readyFile
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/octet-stream"
                        putExtra(Intent.EXTRA_TITLE, readyFile.name)
                    }
                    try {
                        startActivityForResult(intent, REQUEST_BACKUP_SAVE)
                    } catch (e: Exception) {
                        pendingBackupFile = null
                        readyFile.delete()
                        toast("Не удалось открыть выбор места сохранения")
                    }
                }
                outputFile = null // файл будет удалён после сохранения или отмены выбора
            } catch (e: Exception) {
                runOnUiThread {
                    progress.dismiss()
                    toast("Ошибка резервного копирования: ${e.message ?: "неизвестная ошибка"}")
                }
            } finally {
                tempZip?.delete()
                outputFile?.delete()
                password?.fill('\u0000')
            }
        }.start()
    }

    private fun backupTimestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun startBackupImportPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/zip", "application/x-zip-compressed"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQUEST_BACKUP_OPEN)
        } catch (e: Exception) {
            toast("Не удалось открыть выбор файла")
        }
    }

    private fun getDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return uri.lastPathSegment
    }

    private fun passwordDialog(title: String, confirm: Boolean, onDone: (CharArray) -> Unit) {
        val first = passwordField("Пароль резервной копии", false)
        val second = if (confirm) passwordField("Повторите пароль", false) else null
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(first)
            if (second != null) addView(second, lp(top = dp(10)))
            addView(label("Пароль не отправляется в интернет и не хранится приложением. Если его потерять, копию нельзя будет открыть.", 12f, cSub).apply {
                setPadding(0, dp(10), 0, 0)
            })
        }
        AlertDialog.Builder(this, dialogTheme()).setTitle(title).setView(box)
            .setPositiveButton("Продолжить", null).setNegativeButton("Отмена", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val a = first.text.toString()
                        val b = second?.text?.toString()
                        if (a.length < 8) { toast("Пароль должен содержать не менее 8 символов"); return@setOnClickListener }
                        if (confirm && a != b) { toast("Пароли не совпадают"); return@setOnClickListener }
                        dialog.dismiss()
                        onDone(a.toCharArray())
                    }
                }
                dialog.show()
                dialog.window?.setBackgroundDrawable(rounded(cDialog, cBorder, 18))
            }
    }

    private fun hasEncryptedBackupHeader(uri: Uri): Boolean = try {
        contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(BACKUP_MAGIC.size)
            val n = input.read(buf)
            n == BACKUP_MAGIC.size && buf.contentEquals(BACKUP_MAGIC)
        } ?: false
    } catch (_: Exception) {
        false
    }

    private fun restoreUnprotectedBackup(uri: Uri) {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Восстановить копию без пароля?")
            .setMessage("ВНИМАНИЕ! Текущие документы и данные документов будут полностью заменены содержимым выбранной копии. Все файлы, которых нет в копии, будут удалены. Продолжить?")
            .setPositiveButton("Восстановить") { _, _ ->
                Thread {
                    val tempZip = File(cacheDir, "restore_${System.currentTimeMillis()}.zip")
                    try {
                        contentResolver.openInputStream(uri)?.use { input -> FileOutputStream(tempZip).use { input.copyTo(it) } }
                            ?: throw Exception("Не удалось прочитать файл")
                        restoreBackupZip(tempZip)
                        runOnUiThread {
                            dir = root
                            query = ""
                            if (::searchBox.isInitialized) searchBox.setText("")
                            refresh()
                            toast("Документы и быстрый доступ восстановлены")
                        }
                    } catch (e: Exception) {
                        runOnUiThread { toast("Ошибка восстановления: ${e.message ?: "файл повреждён или несовместим"}") }
                    } finally { tempZip.delete() }
                }.start()
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun confirmProtectedRestore(uri: Uri) {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Полностью заменить данные?")
            .setMessage("Текущие документы и данные документов будут удалены и заменены содержимым выбранной резервной копии. Продолжить?")
            .setPositiveButton("Продолжить") { _, _ -> askBackupPasswordForImport(uri) }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun askBackupPasswordForImport(uri: Uri) {
        passwordDialog("Открыть резервную копию", false) { password ->
            Thread {
                val tempZip = File(cacheDir, "restore_${System.currentTimeMillis()}.zip")
                try {
                    contentResolver.openInputStream(uri)?.use { input -> decryptBackup(input, tempZip, password) }
                        ?: throw Exception("Не удалось прочитать файл")
                    restoreBackupZip(tempZip)
                    runOnUiThread {
                        dir = root
                        query = ""
                        if (::searchBox.isInitialized) searchBox.setText("")
                        refresh()
                        toast("Документы и быстрый доступ восстановлены")
                    }
                } catch (e: Exception) {
                    runOnUiThread { toast("Ошибка восстановления: ${e.message ?: "проверь пароль и файл"}") }
                } finally {
                    tempZip.delete()
                    password.fill('\u0000')
                }
            }.start()
        }
    }

    private fun createBackupZip(destination: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(destination))).use { zip ->
            // Явная запись каталога нужна, чтобы корректно восстанавливалась даже пустая копия.
            zip.putNextEntry(ZipEntry("docs/"))
            zip.closeEntry()
            if (root.exists()) root.walkTopDown().filter { it.isFile }.forEach { file ->
                val relative = file.relativeTo(root).invariantSeparatorsPath
                if (relative.isBlank() || relative.startsWith("../")) return@forEach
                zip.putNextEntry(ZipEntry("docs/$relative"))
                FileInputStream(file).use { it.copyTo(zip) }
                zip.closeEntry()
            }
            // Карточки «Быстрый доступ» хранятся не в docs, а в SharedPreferences.
            // Поэтому отдельно добавляем их настройки в архив.
            val defaultTiles = "Удостоверение личности|id\nВодительские права|license\nПаспорт|passport"
            val tilesData = (prefs.getString("tiles", defaultTiles) ?: defaultTiles)
                .toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry("APP_SETTINGS/tiles.txt"))
            zip.write(tilesData)
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("BACKUP_INFO.txt"))
            zip.write("My Documents backup v2".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    private fun deriveBackupKey(password: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password, salt, 310_000, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally { spec.clearPassword() }
    }

    private fun encryptBackup(source: File, output: java.io.OutputStream, password: CharArray) {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveBackupKey(password, salt), GCMParameterSpec(128, iv))
        BufferedOutputStream(output).use { out ->
            out.write(BACKUP_MAGIC); out.write(salt); out.write(iv); out.flush()
            CipherOutputStream(out, cipher).use { encrypted -> FileInputStream(source).use { it.copyTo(encrypted) } }
        }
    }

    private fun decryptBackup(input: java.io.InputStream, destination: File, password: CharArray) {
        val data = DataInputStream(BufferedInputStream(input))
        val magic = ByteArray(BACKUP_MAGIC.size)
        try { data.readFully(magic) } catch (_: Exception) { throw Exception("Неверный формат") }
        if (!magic.contentEquals(BACKUP_MAGIC)) throw Exception("Неверный формат")
        val salt = ByteArray(16); val iv = ByteArray(12)
        try {
            data.readFully(salt)
            data.readFully(iv)
        } catch (_: Exception) {
            throw Exception("Повреждённый заголовок")
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveBackupKey(password, salt), GCMParameterSpec(128, iv))
        CipherInputStream(data, cipher).use { decrypted -> FileOutputStream(destination).use { decrypted.copyTo(it) } }
    }

    private fun restoreBackupZip(zipFile: File) {
        // Временные каталоги располагаются рядом с filesDir/docs, чтобы переименование
        // не пересекало разные файловые разделы и могло корректно завершиться на Android.
        val staging = File(filesDir, ".restore_staging").apply {
            deleteRecursively()
            if (!mkdirs()) throw Exception("Не удалось подготовить временную папку")
        }
        var hasBackupInfo = false
        try {
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    if (name.startsWith("/") || name.split('/').any { it == ".." }) {
                        throw Exception("Недопустимый путь в архиве")
                    }
                    if (name == "BACKUP_INFO.txt") hasBackupInfo = true
                    val out = File(staging, name).canonicalFile
                    if (!out.toPath().startsWith(staging.canonicalFile.toPath())) {
                        throw Exception("Недопустимый путь в архиве")
                    }
                    if (entry.isDirectory) {
                        if (!out.exists() && !out.mkdirs()) throw Exception("Не удалось создать папку")
                    } else {
                        out.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw Exception("Не удалось создать папку") }
                        FileOutputStream(out).use { zip.copyTo(it) }
                    }
                    zip.closeEntry()
                }
            }

            val restoredDocs = File(staging, "docs")
            if (!hasBackupInfo || !restoredDocs.isDirectory) {
                throw Exception("Файл не является резервной копией My Documents")
            }

            // Настройки карточек быстрого доступа находятся отдельно от файлов документов.
            // Считываем их до очистки staging-папки.
            val tilesFile = File(staging, "APP_SETTINGS/tiles.txt")
            val restoredTiles = if (tilesFile.isFile && tilesFile.length() <= 1024 * 1024) {
                tilesFile.readText(Charsets.UTF_8).takeIf { raw ->
                    raw.isNotBlank() && raw.lines().filter { it.isNotBlank() }.all { line ->
                        val parts = line.split('|', limit = 2)
                        parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()
                    }
                }
            } else null

            val old = File(filesDir, ".docs_before_restore")
            old.deleteRecursively()
            // Сначала убираем старые данные целиком. Если установка копии не удастся,
            // возвращаем прежнюю папку обратно.
            if (root.exists() && !root.renameTo(old)) {
                throw Exception("Не удалось временно убрать текущие документы")
            }
            if (!restoredDocs.renameTo(root)) {
                if (old.exists()) old.renameTo(root)
                throw Exception("Не удалось установить данные из резервной копии")
            }
            old.deleteRecursively()

            // Применяем сохранённые карточки быстрого доступа после успешной замены документов.
            if (restoredTiles != null) {
                prefs.edit().putString("tiles", restoredTiles).commit()
            }
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun chooseLockType(onChosen: (String) -> Unit) {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Тип защиты")
            .setItems(arrayOf("Код доступа (только цифры)", "Пароль (буквы и цифры)")) { _, i ->
                onChosen(if (i == 0) "pin" else "pass")
            }
            .showGlass()
    }

    private fun askCurrentPassword(onOk: () -> Unit) {
        val pin = lockType() == "pin"
        val input = passwordField(if (pin) "Текущий код доступа" else "Текущий пароль", pin)
        val wrap = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Подтверждение")
            .setView(wrap)
            .setPositiveButton("OK") { _, _ ->
                if (checkPassword(input.text.toString())) onOk()
                else toast(if (pin) "Неверный код" else "Неверный пароль")
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun askNewPassword(type: String) {
        val pin = type == "pin"
        val p1 = passwordField(if (pin) "Новый код (минимум 4 цифры)" else "Новый пароль", pin)
        val p2 = passwordField(if (pin) "Повторите код" else "Повторите пароль", pin)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(p1)
            addView(p2, lp(top = dp(8)))
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(if (pin) "Новый код доступа" else "Новый пароль")
            .setView(wrap)
            .setPositiveButton("Сохранить") { _, _ ->
                val a = p1.text.toString()
                val b = p2.text.toString()
                when {
                    a.length < 4 -> {
                        toast(if (pin) "Минимум 4 цифры" else "Минимум 4 символа")
                        askNewPassword(type)
                    }
                    a != b -> {
                        toast(if (pin) "Коды не совпадают" else "Пароли не совпадают")
                        askNewPassword(type)
                    }
                    else -> {
                        savePassword(a, type)
                        toast(if (pin) "Код доступа установлен" else "Пароль установлен")
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun passwordField(hintText: String, pin: Boolean = false) = EditText(this).apply {
        hint = hintText
        inputType = if (pin) {
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        setTextColor(if (dark) Color.WHITE else Color.BLACK)
        setHintTextColor(Color.GRAY)
    }

    // ===================== Главный экран =====================

    private fun enterMain() {
        screen = 2
        showMain()
        handlePendingShare()
    }

    private data class Tile(val name: String, val icon: String)

    private val tileIcons = listOf(
        "Банковская карта" to "card",
        "Здоровье" to "health",
        "Дом" to "home",
        "Авто" to "car",
        "Работа" to "work",
        "Удостоверение" to "id",
        "Права" to "license",
        "Паспорт" to "passport",
        "Папка" to "folder"
    )

    private fun loadTiles(): List<Tile> {
        val raw = prefs.getString("tiles", null)
            ?: "Удостоверение личности|id\nВодительские права|license\nПаспорт|passport"
        return raw.split('\n').filter { it.contains('|') }.map {
            val parts = it.split('|', limit = 2)
            Tile(parts[0], parts[1])
        }
    }

    private fun saveTiles(list: List<Tile>) {
        prefs.edit().putString("tiles", list.joinToString("\n") { it.name + "|" + it.icon }).apply()
    }

    private fun col(v: Long) = v.toInt()

    private fun baseColor(kind: String): Int = when (kind) {
        "id" -> col(0xFF0067C0)
        "license" -> col(0xFF107C10)
        "passport" -> col(0xFF8764B8)
        "card" -> col(0xFFCA5010)
        "health" -> col(0xFFD13438)
        "home" -> col(0xFF038387)
        "car" -> col(0xFF4F6BED)
        "work" -> col(0xFF9A5B2E)
        "requisites" -> col(0xFF0E8A7D)
        "pdf" -> col(0xFFD13438)
        "doc" -> col(0xFF2B79D8)
        "sheet" -> col(0xFF107C10)
        "slides" -> col(0xFFCA5010)
        "image" -> col(0xFF038387)
        "archive" -> col(0xFFB8860B)
        "audio" -> col(0xFF8764B8)
        "video" -> col(0xFFC239B3)
        "folder" -> cPrimary
        else -> cSub
    }

    private fun blend(x: Int, y: Int, t: Float): Int {
        fun ch(sh: Int) = ((((x shr sh) and 0xFF) * (1 - t)) + (((y shr sh) and 0xFF) * t)).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun tint(kind: String): Int {
        val c = baseColor(kind)
        return if (dark) blend(c, Color.WHITE, 0.3f) else c
    }

    private fun kindFor(f: File): String =
        if (f.isDirectory) "folder" else when (f.extension.lowercase()) {
            "pdf" -> "pdf"
            "doc", "docx", "odt", "rtf" -> "doc"
            "xls", "xlsx", "csv", "ods" -> "sheet"
            "ppt", "pptx", "odp" -> "slides"
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif" -> "image"
            "zip", "rar", "7z", "tar", "gz" -> "archive"
            "mp3", "wav", "m4a", "ogg", "flac", "aac" -> "audio"
            "mp4", "mkv", "mov", "avi", "webm", "3gp" -> "video"
            "txt", "md", "log" -> "text"
            "mdreq" -> "requisites"
            else -> "file"
        }

    private fun plural(n: Int): String {
        val m100 = n % 100
        val m10 = n % 10
        val w = if (m100 in 11..14) "документов" else when (m10) {
            1 -> "документ"
            2, 3, 4 -> "документа"
            else -> "документов"
        }
        return "$n $w"
    }

    private fun iconButton(kind: String, size: Int = 44, color: Int = cText, onClick: () -> Unit): FrameLayout {
        val fl = FrameLayout(this)
        fl.background = circleRipple()
        fl.isClickable = true
        fl.isFocusable = true
        fl.addView(IconView(this, kind, color), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        fl.layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        fl.setOnClickListener { onClick() }
        return fl
    }

    private fun iconBadge(kind: String): FrameLayout {
        val c = tint(kind)
        val fl = FrameLayout(this)
        fl.background = rounded(a(c, 0x26), null, 10)
        fl.addView(IconView(this, kind, c), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        fl.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        return fl
    }

    private fun showMain() {
        query = ""
        typeFilter = null
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        page.setOnApplyWindowInsetsListener { v, ins ->
            v.setPadding(
                dp(16) + ins.systemWindowInsetLeft,
                dp(8) + ins.systemWindowInsetTop,
                dp(16) + ins.systemWindowInsetRight,
                dp(8) + ins.systemWindowInsetBottom
            )
            ins
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        backView = iconButton("back") { goUp() }
        titleView = label("My Documents", 22f, cText, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(backView)
        header.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(iconButton("newfolder", 42) { askNewFolder() })
        header.addView(iconButton("theme", 42) {
            prefs.edit().putInt("theme", if (dark) 1 else 2).apply()
            initColors()
            showMain()
        })
        header.addView(iconButton("settings", 42) { showSecurityMenu() })
        page.addView(header)

        val searchWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(cSurface, cBorder, 16)
            setPadding(dp(12), dp(2), dp(6), dp(2))
            elevation = if (dark) 0f else dp(2).toFloat()
        }
        searchWrap.addView(
            IconView(this, "search", cSub),
            LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) }
        )
        val clearBtn = iconButton("close", 34, cSub) { searchBox.setText("") }.apply {
            visibility = View.GONE
        }
        searchBox = EditText(this).apply {
            hint = "Поиск по файлам и реквизитам"
            setSingleLine(true)
            setTextColor(cText)
            setHintTextColor(cSub)
            background = null
            setPadding(0, dp(10), 0, dp(10))
            textSize = 15f
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString().orEmpty()
                    clearBtn.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                    if (query.isBlank()) typeFilter = null
                    refresh()
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        searchWrap.addView(searchBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchWrap.addView(clearBtn)
        page.addView(searchWrap, lp(top = dp(10), bottom = dp(10)))

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        scroll.addView(
            listBox,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        page.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        addButton = label("+ Добавить документ", 16f, cOnPrimary, true).apply {
            gravity = Gravity.CENTER
            background = roundedRipple(a(cPrimary, 0xF2), null, 18, onPrimary = true)
            elevation = dp(4).toFloat()
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setOnClickListener { showAddMenu() }
            applyPressScale()
        }
        bottomBar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(bottomBar, lp())

        setContentView(page)
        refresh()
    }

    private fun sectionTitle(t: String) =
        label(t.uppercase(Locale.getDefault()), 11.5f, cSub, true).apply {
            letterSpacing = 0.08f
            setPadding(dp(4), dp(14), 0, dp(8))
        }

    private fun tilesView(tiles: List<Tile>): View {
        val cells = ArrayList<View>()
        for (t in tiles) cells.add(tileView(t))
        cells.add(plusTile())
        val colBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun cellParams() = LinearLayout.LayoutParams(0, dp(100), 1f).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        }
        var i = 0
        while (i < cells.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(cells[i], cellParams())
            if (i + 1 < cells.size) row.addView(cells[i + 1], cellParams())
            else row.addView(View(this), cellParams())
            colBox.addView(row)
            i += 2
        }
        return colBox
    }

    private fun tileView(t: Tile): View {
        val c = tint(t.icon)
        val count = File(root, t.name).listFiles()?.size ?: 0
        val normalBg = roundedRipple(a(c, if (dark) 0x33 else 0x22), cBorder, 16)
        val hoverBg = rounded(a(c, if (dark) 0x55 else 0x3D), cPrimary, 16)
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = normalBg
            elevation = if (dark) 0f else dp(2).toFloat()
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isClickable = true
            isFocusable = true
            applyPressScale(0.97f)
        }

        // Верхняя строка: иконка в мягком бейдже и кнопка меню плитки
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconPill = FrameLayout(this).apply {
            background = rounded(a(c, if (dark) 0x38 else 0x28), null, 11)
            addView(IconView(this@MainActivity, t.icon, c), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        top.addView(iconPill, LinearLayout.LayoutParams(dp(36), dp(36)))
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val menuBtn = FrameLayout(this).apply {
            background = circleRipple()
            isClickable = true
            isFocusable = true
            addView(
                IconView(this@MainActivity, "more", cSub),
                FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
            )
            setOnClickListener { showTileMenu(t) }
        }
        top.addView(
            menuBtn,
            LinearLayout.LayoutParams(dp(32), dp(32)).apply {
                marginEnd = -dp(8)
                topMargin = -dp(6)
            }
        )
        tile.addView(
            top,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        tile.addView(View(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        tile.addView(label(t.name, 14f, cText, true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        tile.addView(label(plural(count), 11f, cSub))

        tile.setOnClickListener {
            val folder = File(root, t.name).apply { mkdirs() }
            dir = folder
            searchBox.setText("")
            refresh()
        }
        // Долгое нажатие: перетащить плитку на другое место
        tile.setOnLongClickListener { v ->
            draggingTile = t.name
            v.isPressed = false
            v.background?.jumpToCurrentState()
            v.animate().cancel()
            v.scaleX = 1f
            v.scaleY = 1f
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            v.alpha = 0.55f
            v.startDragAndDrop(
                ClipData.newPlainText("tile", t.name),
                View.DragShadowBuilder(v),
                null,
                0
            )
            true
        }
        tile.setOnDragListener(tileDropListener(t.name, normalBg, hoverBg))
        return tile
    }

    private fun tileDropListener(
        targetName: String?,
        normalBg: Drawable? = null,
        hoverBg: Drawable? = null
    ) = View.OnDragListener { v, ev ->
        when (ev.action) {
            DragEvent.ACTION_DRAG_ENTERED -> {
                if (hoverBg != null) v.background = hoverBg
                v.scaleX = 1.02f
                v.scaleY = 1.02f
            }
            DragEvent.ACTION_DRAG_EXITED -> {
                if (normalBg != null) v.background = normalBg
                v.scaleX = 1f
                v.scaleY = 1f
            }
            DragEvent.ACTION_DROP -> {
                if (normalBg != null) v.background = normalBg
                v.scaleX = 1f
                v.scaleY = 1f
                val droppedFile = draggingFile
                val fromTile = draggingTile
                if (droppedFile != null && targetName != null) {
                    val targetDir = File(root, targetName)
                    v.post { transfer(listOf(droppedFile), targetDir, true) }
                } else if (fromTile != null) {
                    v.post { moveTile(fromTile, targetName) }
                }
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                v.isPressed = false
                v.alpha = 1f
                if (normalBg != null) v.background = normalBg
                v.background?.jumpToCurrentState()
                v.animate().cancel()
                v.scaleX = 1f
                v.scaleY = 1f
                draggingTile = null
                draggingFile = null
            }
        }
        true
    }

    /** Переносит плитку [from] на место плитки [to] (null — в конец). */
    private fun moveTile(from: String?, to: String?) {
        if (from == null || from == to) return
        val list = loadTiles().toMutableList()
        val fi = list.indexOfFirst { it.name == from }
        if (fi < 0) return
        val target = if (to == null) list.size else list.indexOfFirst { it.name == to }
        val item = list.removeAt(fi)
        val at = if (target < 0) list.size else minOf(target, list.size)
        list.add(at, item)
        saveTiles(list)
        refresh()
    }

    private fun plusTile(): View {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedRipple(cSurface, cBorder, 16)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isClickable = true
            isFocusable = true
            applyPressScale(0.97f)
        }
        tile.addView(IconView(this, "plus", cSub), LinearLayout.LayoutParams(dp(28), dp(28)))
        tile.addView(View(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        tile.addView(label("Новая плитка", 14f, cSub, true))
        tile.setOnClickListener { askNewTile() }
        tile.setOnDragListener(tileDropListener(null))
        return tile
    }

    private fun showTileMenu(t: Tile) {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(t.name)
            .setItems(arrayOf("Переименовать", "Убрать плитку")) { _, i ->
                if (i == 0) askRenameTile(t) else confirmRemoveTile(t)
            }
            .showGlass()
    }

    private fun askRenameTile(t: Tile) {
        val input = EditText(this).apply {
            setText(t.name)
            setSingleLine(true)
            selectAll()
            setTextColor(dialogText())
            setHintTextColor(Color.GRAY)
        }
        val wrap = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Переименовать плитку")
            .setView(wrap)
            .setPositiveButton("OK") { _, _ ->
                val name = input.text.toString().trim().replace('/', '_')
                val tiles = loadTiles()
                when {
                    name.isEmpty() || name == t.name -> {}
                    tiles.any { it.name == name } -> toast("Такая плитка уже есть")
                    File(root, name).exists() -> toast("Папка с таким именем уже есть")
                    else -> {
                        val old = File(root, t.name)
                        val dst = File(root, name)
                        if (old.exists() && !old.renameTo(dst)) {
                            toast("Не удалось переименовать")
                        } else {
                            if (dst.exists()) moveFolderMeta(old, dst)
                            saveTiles(tiles.map { if (it.name == t.name) Tile(name, it.icon) else it })
                            refresh()
                        }
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun askNewTile(onDone: ((File) -> Unit)? = null, onCancel: (() -> Unit)? = null) {
        val input = EditText(this).apply {
            hint = "Название (например, Полис)"
            setSingleLine(true)
            setTextColor(dialogText())
            setHintTextColor(Color.GRAY)
        }
        val wrap = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Новая плитка")
            .setView(wrap)
            .setPositiveButton("Далее") { _, _ ->
                val name = input.text.toString().trim().replace('/', '_')
                when {
                    name.isEmpty() -> onCancel?.invoke()
                    loadTiles().any { it.name == name } -> {
                        toast("Такая плитка уже есть")
                        onCancel?.invoke()
                    }
                    else -> chooseTileIcon(name, onDone, onCancel)
                }
            }
            .setNegativeButton("Отмена") { _, _ -> onCancel?.invoke() }
            .setOnCancelListener { onCancel?.invoke() }
            .showGlass()
    }

    private fun chooseTileIcon(name: String, onDone: ((File) -> Unit)?, onCancel: (() -> Unit)?) {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Иконка")
            .setItems(tileIcons.map { it.first }.toTypedArray()) { _, i ->
                val list = loadTiles().toMutableList()
                if (list.none { it.name == name }) list.add(Tile(name, tileIcons[i].second))
                saveTiles(list)
                val folder = File(root, name).apply { mkdirs() }
                if (screen == 2) refresh()
                onDone?.invoke(folder)
            }
            .setOnCancelListener { onCancel?.invoke() }
            .showGlass()
    }

    private fun confirmRemoveTile(t: Tile) {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Убрать плитку «${t.name}»?")
            .setMessage("Документы внутри останутся в папке.")
            .setPositiveButton("Убрать") { _, _ ->
                saveTiles(loadTiles().filter { it.name != t.name })
                refresh()
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun buildRow(f: File): View {
        val normalBg = roundedRipple(cSurface, cBorder, 14)
        val hoverBg = rounded(a(cPrimary, if (dark) 0x35 else 0x22), cPrimary, 14)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = normalBg
            elevation = if (dark) 0f else dp(1).toFloat()
            setPadding(dp(12), dp(10), dp(4), dp(10))
            isClickable = true
            isFocusable = true
            applyPressScale(0.985f)
        }
        val kind = kindFor(f)
        row.addView(iconBadge(kind))

        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val displayTitle = if (kind == "requisites" || kind == "text") f.nameWithoutExtension else f.name
        textCol.addView(label(displayTitle, 15.5f, cText, f.isDirectory || kind == "requisites").apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        val info = when {
            f.isDirectory -> "${f.listFiles()?.size ?: 0} элем."
            kind == "requisites" -> {
                val n = loadRequisitesDoc(f).fields.size
                "Реквизиты · $n ${pluralFields(n)}"
            }
            else -> formatSize(f.length()) + " · " + formatDate(f.lastModified())
        }
        textCol.addView(label(info, 12f, cSub))
        row.addView(
            textCol,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(12); marginEnd = dp(4) }
        )
        if (selectMode && !f.isDirectory) {
            // Режим выбора: кружок слева направо, нажатие отмечает документ
            val ind = FrameLayout(this)
            fun drawInd() {
                ind.removeAllViews()
                ind.addView(
                    IconView(
                        this@MainActivity,
                        if (selected.contains(f.absolutePath)) "check_on" else "check_off",
                        cPrimary
                    ),
                    FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
                )
            }
            drawInd()
            ind.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            row.addView(ind)
            row.setOnClickListener {
                if (!selected.remove(f.absolutePath)) selected.add(f.absolutePath)
                if (selected.isEmpty()) {
                    exitSelect()
                } else {
                    drawInd()
                    updateBottomBar()
                }
            }
        } else {
            row.addView(iconButton("more", 40) { showItemMenu(f) })
            row.setOnClickListener {
                if (f.isDirectory) {
                    dir = f
                    searchBox.setText("")
                    refresh()
                } else {
                    openFile(f)
                }
            }
            // Долгое нажатие: перетащить файл/папку на плитку или в другую папку
            row.setOnLongClickListener { v ->
                draggingFile = f
                draggingTile = null
                v.isPressed = false
                v.background?.jumpToCurrentState()
                v.animate().cancel()
                v.scaleX = 1f
                v.scaleY = 1f
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                v.alpha = 0.55f
                v.startDragAndDrop(
                    ClipData.newPlainText("file", f.absolutePath),
                    View.DragShadowBuilder(v),
                    null,
                    0
                )
                true
            }
            if (f.isDirectory) {
                row.setOnDragListener { v, ev ->
                    when (ev.action) {
                        DragEvent.ACTION_DRAG_ENTERED -> {
                            v.background = hoverBg
                            v.scaleX = 1.015f
                            v.scaleY = 1.015f
                        }
                        DragEvent.ACTION_DRAG_EXITED -> {
                            v.background = normalBg
                            v.scaleX = 1f
                            v.scaleY = 1f
                        }
                        DragEvent.ACTION_DROP -> {
                            v.background = normalBg
                            v.scaleX = 1f
                            v.scaleY = 1f
                            val srcFile = draggingFile
                            if (srcFile != null && srcFile != f && !isInsideDir(f, srcFile)) {
                                v.post { transfer(listOf(srcFile), f, true) }
                            }
                        }
                        DragEvent.ACTION_DRAG_ENDED -> {
                            v.isPressed = false
                            v.background = normalBg
                            v.background?.jumpToCurrentState()
                            v.animate().cancel()
                            v.scaleX = 1f
                            v.scaleY = 1f
                            v.alpha = 1f
                            draggingFile = null
                        }
                    }
                    true
                }
            } else {
                row.setOnDragListener { v, ev ->
                    if (ev.action == DragEvent.ACTION_DRAG_ENDED) {
                        v.isPressed = false
                        v.background?.jumpToCurrentState()
                        v.animate().cancel()
                        v.scaleX = 1f
                        v.scaleY = 1f
                        v.alpha = 1f
                        draggingFile = null
                    }
                    true
                }
            }
        }
        return row
    }

    // ===================== Карточки документов =====================

    private val bmpCache = LruCache<String, Bitmap>(6)

    private fun loadBitmap(f: File, maxDim: Int): Bitmap? {
        val key = f.absolutePath + f.lastModified() + maxDim
        if (maxDim <= 1200) bmpCache.get(key)?.let { return it }
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = BitmapFactory.decodeFile(f.absolutePath, opts) ?: return null

            val rot = when (
                ExifInterface(f.absolutePath)
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            ) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (rot != 0f) {
                val mx = Matrix()
                mx.postRotate(rot)
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, mx, true)
            }
            val big = maxOf(bmp.width, bmp.height)
            if (big > maxDim) {
                val k = maxDim / big.toFloat()
                bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true)
            }
            if (maxDim <= 1200) bmpCache.put(key, bmp)
            bmp
        } catch (e: Throwable) {
            null
        }
    }

    // ----- PDF -----

    private val pdfLock = Any()

    /** Рисует страницу PDF в картинку. Возвращает картинку и число страниц. */
    private fun renderPdf(f: File, pageIndex: Int, targetW: Int): Pair<Bitmap, Int>? =
        synchronized(pdfLock) {
            try {
                ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    val r = PdfRenderer(pfd)
                    try {
                        val count = r.pageCount
                        if (count == 0) {
                            null
                        } else {
                            val page = r.openPage(pageIndex.coerceIn(0, count - 1))
                            try {
                                val h = (targetW * page.height / page.width.toFloat()).toInt().coerceAtLeast(1)
                                val bmp = Bitmap.createBitmap(targetW, h, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                Pair(bmp, count)
                            } finally {
                                page.close()
                            }
                        }
                    } finally {
                        r.close()
                    }
                }
            } catch (e: Throwable) {
                null
            }
        }

    /** Превью PDF для карточки: верхняя часть первой страницы в пропорциях карточки. */
    private fun loadPdfCard(f: File): Bitmap? {
        val key = "pdf" + f.absolutePath + f.lastModified()
        bmpCache.get(key)?.let { return it }
        val first = renderPdf(f, 0, 1100)?.first ?: return null
        var bmp = first
        if (bmp.width.toFloat() / bmp.height < 1.2f) {
            val cropH = minOf((bmp.width / 1.586f).toInt(), bmp.height)
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, cropH)
        }
        bmpCache.put(key, bmp)
        return bmp
    }

    /** Полноэкранный просмотр PDF: страницы листаются кнопками, можно увеличивать. */
    private fun viewPdf(f: File) {
        val dlg = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val box = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val zoom = ZoomImageView(this)
        box.addView(
            zoom,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        box.addView(
            iconButton("close", 48, Color.WHITE) { dlg.dismiss() },
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END)
                .apply { setMargins(0, dp(32), dp(8), 0) }
        )
        box.addView(
            iconButton("external", 48, Color.WHITE) { openExternal(f) },
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END)
                .apply { setMargins(0, dp(32), dp(56), 0) }
        )

        var page = 0
        var total = 1
        var token = 0
        val counter = label("", 14f, Color.WHITE, true)
        lateinit var load: (Int) -> Unit
        load = { idx ->
            val t = ++token
            Thread {
                val res = renderPdf(f, idx, 1800)
                runOnUiThread {
                    if (t == token && dlg.isShowing) {
                        if (res != null) {
                            page = idx.coerceIn(0, res.second - 1)
                            total = res.second
                            zoom.setImageBitmap(res.first)
                            counter.text = "${page + 1} / $total"
                        } else {
                            toast("Не удалось открыть здесь, открываю другим приложением")
                            dlg.dismiss()
                            openExternal(f)
                        }
                    }
                }
            }.start()
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(0xB3000000.toInt(), null, 24)
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }
        bar.addView(iconButton("back", 44, Color.WHITE) { if (page > 0) load(page - 1) })
        bar.addView(counter.apply { setPadding(dp(12), 0, dp(12), 0) })
        bar.addView(iconButton("next", 44, Color.WHITE) { if (page < total - 1) load(page + 1) })
        box.addView(
            bar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = dp(28) }
        )

        dlg.setContentView(box)
        dlg.show()
        load(0)
    }

    /** Полноэкранный просмотр изображения с увеличением. */
    private fun viewImage(f: File) {
        val dlg = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val box = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val zoom = ZoomImageView(this)
        zoom.onTap = { dlg.dismiss() }
        box.addView(
            zoom,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        box.addView(
            iconButton("close", 48, Color.WHITE) { dlg.dismiss() },
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END)
                .apply { setMargins(0, dp(32), dp(8), 0) }
        )
        box.addView(
            iconButton("external", 48, Color.WHITE) { openExternal(f) },
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END)
                .apply { setMargins(0, dp(32), dp(56), 0) }
        )
        box.addView(
            label(f.name, 13f, Color.WHITE).apply { setPadding(dp(16), 0, dp(16), dp(24)) },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        )
        dlg.setContentView(box)
        dlg.show()
        Thread {
            val bmp = loadBitmap(f, 2600)
            runOnUiThread {
                if (!dlg.isShowing) return@runOnUiThread
                if (bmp != null) zoom.setImageBitmap(bmp)
                else {
                    toast("Не удалось открыть здесь, открываю другим приложением")
                    dlg.dismiss()
                    openExternal(f)
                }
            }
        }.start()
    }

    private fun solidSurface(): Int = if (dark) 0xFF2A2E38.toInt() else 0xFFFFFFFF.toInt()

    /** Сильное размытие: уменьшаем картинку и несколько раз сглаживаем. */
    private fun tinyBlur(b: Bitmap): Bitmap {
        val w = 64
        val h = (w.toFloat() * b.height / b.width).toInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(b, w, h, true).copy(Bitmap.Config.ARGB_8888, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        repeat(4) { boxBlur(px, w, h, 7) }
        small.setPixels(px, 0, w, 0, 0, w, h)
        return small
    }

    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
        val tmp = IntArray(px.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var red = 0
                var green = 0
                var blue = 0
                var n = 0
                for (k in -r..r) {
                    val c = px[y * w + (x + k).coerceIn(0, w - 1)]
                    red += (c shr 16) and 0xFF
                    green += (c shr 8) and 0xFF
                    blue += c and 0xFF
                    n++
                }
                tmp[y * w + x] = (0xFF shl 24) or ((red / n) shl 16) or ((green / n) shl 8) or (blue / n)
            }
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                var red = 0
                var green = 0
                var blue = 0
                var n = 0
                for (k in -r..r) {
                    val c = tmp[(y + k).coerceIn(0, h - 1) * w + x]
                    red += (c shr 16) and 0xFF
                    green += (c shr 8) and 0xFF
                    blue += c and 0xFF
                    n++
                }
                px[y * w + x] = (0xFF shl 24) or ((red / n) shl 16) or ((green / n) shl 8) or (blue / n)
            }
        }
    }

    /** Превью PDF целиком (вся первая страница). */
    private fun loadPdfFull(f: File): Bitmap? {
        val key = "pdffull" + f.absolutePath + f.lastModified()
        bmpCache.get(key)?.let { return it }
        val bmp = renderPdf(f, 0, 1100)?.first ?: return null
        bmpCache.put(key, bmp)
        return bmp
    }

    /**
     * Лицевая часть карточки документа.
     * stackMode = true: фиксированный размер для стопки (PDF — верхняя часть страницы).
     * stackMode = false: одиночная карточка; PDF показывается целиком.
     */
    private fun docFace(f: File, cardW: Int, stackMode: Boolean): FrameLayout {
        val radius = dp(20).toFloat()
        val pdf = kindFor(f) == "pdf"
        val frame = FrameLayout(this).apply {
            background = rounded(if (pdf) Color.WHITE else if (stackMode) solidSurface() else cSurface, null, 20)
            elevation = if (stackMode) 0f else dp(6).toFloat()
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
                }
            }
        }
        // Размытая подложка: заполняет карточку, если фото другой формы
        val bg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setColorFilter(Color.argb(70, 0, 0, 0))
        }
        frame.addView(
            bg,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        frame.addView(
            iv,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        if (pdf) {
            frame.addView(
                label("PDF", 11f, cOnPrimary, true).apply {
                    background = rounded(a(cPrimary, 0xE6), null, 6)
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply { setMargins(0, dp(10), dp(10), 0) }
            )
        }
        Thread {
            val bmp = when {
                pdf && stackMode -> loadPdfCard(f)
                pdf -> loadPdfFull(f)
                else -> loadBitmap(f, 1100)
            }
            runOnUiThread {
                if (bmp == null) return@runOnUiThread
                val actual = bmp.width.toFloat() / bmp.height
                if (stackMode) {
                    if (pdf || actual in 1.2f..1.8f) {
                        iv.scaleType = ImageView.ScaleType.CENTER_CROP
                        bg.visibility = View.GONE
                    } else {
                        iv.scaleType = ImageView.ScaleType.FIT_CENTER
                        bg.visibility = View.VISIBLE
                        bg.setImageBitmap(tinyBlur(bmp))
                    }
                } else {
                    val ratio = if (pdf) actual else actual.coerceIn(1.2f, 1.8f)
                    var w = cardW
                    val maxH = (resources.displayMetrics.heightPixels * 0.62f).toInt()
                    if (w / ratio > maxH) w = (maxH * ratio).toInt()
                    val lpf = frame.layoutParams
                    if (lpf != null) {
                        lpf.width = w
                        lpf.height = (w / ratio).toInt()
                        frame.layoutParams = lpf
                    }
                    iv.scaleType =
                        if (pdf || actual in 1.2f..1.8f) ImageView.ScaleType.FIT_XY
                        else ImageView.ScaleType.FIT_CENTER
                }
                iv.setImageBitmap(bmp)
            }
        }.start()
        return frame
    }

    /** Одна карточка документа (когда в папке один документ-картинка или PDF). */
    private fun docCard(f: File): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val cardW = resources.displayMetrics.widthPixels - dp(32) - dp(8)
        val frame = docFace(f, cardW, false)
        wrap.addView(
            frame,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (cardW / 1.586f).toInt())
                .apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
        )

        val cap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, 0, 0)
        }
        cap.addView(
            label(f.nameWithoutExtension, 14f, cText, true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        cap.addView(iconButton("more", 40) { showItemMenu(f) })
        wrap.addView(
            cap,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        // Быстрый доступ к реквизитам прямо под превью документа.
        wrap.addView(metadataQuickPanel(f), lp(top = dp(6), bottom = dp(8)))

        frame.setOnClickListener { openFile(f) }
        frame.setOnLongClickListener { showItemMenu(f); true }
        return wrap
    }

    /** Компактные реквизиты под карточкой PDF/изображения: значения можно копировать сразу. */
    private fun metadataQuickPanel(document: File): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded(cSurface, cBorder, 12)
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(label("Реквизиты и примечания", 13f, cText, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(label("Открыть / изменить  ›", 12f, cPrimary, true).apply {
            setOnClickListener { showMetadata(document) }
        })
        box.addView(header, lp(bottom = dp(5)))

        val savedMeta = loadMeta(document)
        val fields = savedMeta.fields
        if (fields.isEmpty()) {
            box.addView(label("Пока нет записей. Добавьте реквизиты или примечание.", 12f, cSub), lp(bottom = dp(6)))
        } else {
            fields.forEach { field ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                val valueText = label("${field.name}: ${field.value}", 13f, cText).apply {
                    maxLines = 2
                    setOnClickListener { copyMetaValue(field.name, field.value) }
                }
                row.addView(valueText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(label("Копировать", 12f, cPrimary, true).apply {
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    minimumHeight = dp(38)
                    background = roundedRipple(cSurface, cBorder, 10)
                    setOnClickListener { copyMetaValue(field.name, field.value) }
                    applyPressScale(0.95f)
                })
                box.addView(row, lp(bottom = dp(3)))
            }
        }
        if (savedMeta.raw.isNotBlank()) {
            box.addView(label("Текст: ${savedMeta.raw}", 12f, cSub).apply {
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            }, lp(top = dp(4), bottom = dp(4)))
        }
        box.addView(label("+ Добавить поле или текст", 12f, cPrimary, true).apply {
            setPadding(dp(8), dp(8), dp(8), dp(6))
            setOnClickListener { showMetadata(document) }
        })
        return box
    }

    private fun copyMetaValue(name: String, value: String) {
        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(name, value))
        toast("Скопировано: $name")
    }


    /** Стопка карточек: смахивайте верхнюю, выберите нужную и нажмите «Открыть». */
    private fun stackSection(list: List<File>): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cardW = resources.displayMetrics.widthPixels - dp(32) - dp(8)
        val cardH = (cardW / 1.586f).toInt()
        val peek = dp(18)
        val vis = minOf(list.size, 3)

        val stack = CardStack(this, cardH, peek)
        stack.setCards(list.map { docFace(it, cardW, true) })
        box.addView(
            stack,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cardH + peek * (vis - 1))
                .apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
        )

        val hint = " · смахните, чтобы переключить"
        val title = centered(label(list[0].nameWithoutExtension, 16f, cText, true)).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val counter = centered(label("1 из ${list.size}$hint", 12f, cSub))
        val cur = intArrayOf(0)
        stack.onTap = { i -> openFile(list[i]) }
        box.addView(title, lp(top = dp(10)))
        box.addView(counter, lp(top = dp(2)))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(
            centered(label("Открыть", 16f, cOnPrimary, true)).apply {
                background = roundedRipple(a(cPrimary, 0xF2), null, 14, onPrimary = true)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setOnClickListener { openFile(list[cur[0]]) }
                applyPressScale()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        actions.addView(iconButton("more", 48) { showItemMenu(list[cur[0]]) })
        box.addView(actions, lp(top = dp(12)))
        // Панель относится к текущему документу в стопке и обновляется при перелистывании.
        val quickHost = FrameLayout(this)
        fun updateQuickPanel() {
            quickHost.removeAllViews()
            quickHost.addView(metadataQuickPanel(list[cur[0]]))
        }
        updateQuickPanel()
        stack.onTopChanged = { i ->
            cur[0] = i
            title.text = list[i].nameWithoutExtension
            counter.text = "${i + 1} из ${list.size}$hint"
            updateQuickPanel()
        }
        box.addView(quickHost, lp(top = dp(8)))
        return box
    }

    // ===================== Поиск с разделением по типу =====================

    private val typeOrder = listOf(
        "folder", "requisites", "pdf", "image", "doc", "sheet", "slides", "text", "archive", "audio", "video", "file"
    )

    private fun typeLabel(k: String) = when (k) {
        "folder" -> "Папки"
        "requisites" -> "Реквизиты"
        "pdf" -> "PDF"
        "image" -> "Фото и изображения"
        "doc" -> "Документы Word"
        "sheet" -> "Таблицы"
        "slides" -> "Презентации"
        "text" -> "Текстовые файлы"
        "archive" -> "Архивы"
        "audio" -> "Аудио"
        "video" -> "Видео"
        else -> "Другие файлы"
    }

    private fun typeShort(k: String) = when (k) {
        "folder" -> "Папки"
        "requisites" -> "Реквизиты"
        "pdf" -> "PDF"
        "image" -> "Фото"
        "doc" -> "Word"
        "sheet" -> "Таблицы"
        "slides" -> "Слайды"
        "text" -> "Текст"
        "archive" -> "Архивы"
        "audio" -> "Аудио"
        "video" -> "Видео"
        else -> "Другое"
    }

    private fun showSearchResults() {
        val groups = items.groupBy { kindFor(it) }
        val requisiteResults = items.filter { !it.isDirectory }.flatMap { file ->
            matchingRequisiteFields(file, query).map { field -> Triple(file, field.name, field.value) }
        }
        if (typeFilter != null && typeFilter != "requisites" && typeFilter !in groups.keys) typeFilter = null

        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        fun chip(text: String, selected: Boolean, onClick: () -> Unit) {
            row.addView(
                label(text, 13f, if (selected) cOnPrimary else cText, selected).apply {
                    background = roundedRipple(
                        if (selected) a(cPrimary, 0xF2) else cSurface,
                        if (selected) null else cBorder,
                        16,
                        onPrimary = selected
                    )
                    setPadding(dp(14), dp(7), dp(14), dp(7))
                    setOnClickListener { onClick() }
                    applyPressScale(0.95f)
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
            )
        }
        chip("Все · ${items.size}", typeFilter == null) {
            typeFilter = null
            refresh()
        }
        val pdfCount = groups["pdf"]?.size ?: 0
        chip("PDF · $pdfCount", typeFilter == "pdf") {
            typeFilter = "pdf"
            refresh()
        }
        chip("Реквизиты · ${requisiteResults.size}", typeFilter == "requisites") {
            typeFilter = "requisites"
            refresh()
        }
        for (k in typeOrder) {
            if (k == "pdf") continue
            val g = groups[k] ?: continue
            chip("${typeShort(k)} · ${g.size}", typeFilter == k) {
                typeFilter = k
                refresh()
            }
        }
        scroll.addView(row)
        listBox.addView(scroll)

        if (typeFilter == "requisites") {
            if (requisiteResults.isEmpty()) {
                listBox.addView(label("По этому запросу реквизиты не найдены", 14f, cSub)
                    .apply { setPadding(dp(4), dp(10), 0, 0) })
            } else {
                listBox.addView(sectionTitle("Найденные реквизиты · ${requisiteResults.size}"))
                requisiteResults.forEach { (document, name, value) ->
                    listBox.addView(buildRequisiteSearchRow(document, name, value), lp(bottom = dp(8)))
                }
            }
            return
        }

        for (k in typeOrder) {
            val g = groups[k] ?: continue
            if (typeFilter != null && typeFilter != k) continue
            listBox.addView(sectionTitle(typeLabel(k) + " · " + g.size))
            for (f in g) listBox.addView(buildRow(f), lp(bottom = dp(8)))
        }
    }

    private fun matchingRequisiteFields(file: File, text: String): List<MetaField> {
        if (file.isDirectory || text.isBlank()) return emptyList()
        val words = text.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return try {
            val fields = if (kindFor(file) == "requisites") {
                loadRequisitesDoc(file).fields
            } else {
                loadMeta(file).fields
            }
            fields.filter { field ->
                val content = (field.name + " " + field.value).lowercase(Locale.ROOT)
                words.any { content.contains(it) }
            }
        } catch (_: Exception) { emptyList() }
    }

    private fun buildRequisiteSearchRow(document: File, name: String, value: String): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cSurface, cBorder, 10)
            setPadding(dp(12), dp(9), dp(10), dp(9))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(label(name, 13f, cSub, true))
        info.addView(label(value, 15f, cText).apply {
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { copyMetaValue(name, value) }
        })
        top.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(label("Копировать", 12f, cPrimary, true).apply {
            setPadding(dp(10), dp(8), dp(10), dp(8))
            minimumHeight = dp(38)
            background = roundedRipple(cSurface, cBorder, 10)
            setOnClickListener { copyMetaValue(name, value) }
            applyPressScale(0.95f)
        })
        card.addView(top)
        card.addView(label("Документ: ${document.name}  ›", 12f, cPrimary, true).apply {
            setPadding(0, dp(8), 0, 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { openFile(document) }
        })
        card.setOnClickListener { openFile(document) }
        return card
    }

    // ===================== Перемещение, копирование, выбор =====================

    private fun enterSelect(f: File) {
        selectMode = true
        selected.clear()
        selected.add(f.absolutePath)
        refresh()
    }

    private fun exitSelect() {
        selectMode = false
        selected.clear()
        refresh()
    }

    private fun selectedFiles(): List<File> =
        selected.map { File(it) }.filter { it.exists() && it.isFile }

    private fun updateBottomBar() {
        bottomBar.removeAllViews()
        if (!selectMode) {
            bottomBar.addView(addButton, lp(top = dp(8)))
            return
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            label("Выбрано: ${selected.size}", 15f, cText, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        head.addView(label("Отмена", 15f, cPrimary, true).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { exitSelect() }
        })
        bottomBar.addView(head, lp(top = dp(6)))

        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun btn(text: String, filled: Boolean, onClick: () -> Unit) {
            btns.addView(
                centered(label(text, 14f, if (filled) cOnPrimary else cText, true)).apply {
                    background = if (filled) roundedRipple(a(cPrimary, 0xF2), null, 12, onPrimary = true) else roundedRipple(cSurface, cBorder, 12)
                    setPadding(dp(8), dp(12), dp(8), dp(12))
                    setOnClickListener { onClick() }
                    applyPressScale(0.96f)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { setMargins(dp(3), dp(4), dp(3), 0) }
            )
        }
        btn("Переместить", true) { pickDestination(selectedFiles(), true) }
        btn("Копировать", false) { pickDestination(selectedFiles(), false) }
        btn("Удалить", false) { confirmDeleteMany(selectedFiles()) }
        bottomBar.addView(btns)
    }

    private fun isInsideDir(candidate: File, parent: File): Boolean {
        val cPath = candidate.canonicalPath
        val pPath = parent.canonicalPath
        return cPath == pPath || cPath.startsWith(pPath + File.separator)
    }

    private fun destinations(exclude: File?, movingItems: List<File> = emptyList()): List<Pair<String, File>> {
        val list = ArrayList<Pair<String, File>>()
        list.add("Главная (все документы)" to root)
        val tiles = loadTiles()
        val tileNames = tiles.map { it.name }.toSet()
        for (t in tiles) {
            val tf = File(root, t.name)
            list.add(("Плитка: " + t.name) to tf)
            addSubfolders(list, tf, "Плитка: " + t.name)
        }
        root.listFiles()
            ?.filter { it.isDirectory && it.name != ".document_data" && it.name !in tileNames }
            ?.sortedBy { it.name.lowercase() }
            ?.forEach { folder ->
                list.add(("Папка: " + folder.name) to folder)
                addSubfolders(list, folder, "Папка: " + folder.name)
            }
        return list.filter { (_, target) ->
            target != exclude && movingItems.none { it.isDirectory && isInsideDir(target, it) }
        }
    }

    private fun addSubfolders(out: MutableList<Pair<String, File>>, parent: File, prefix: String) {
        parent.listFiles()
            ?.filter { it.isDirectory && it.name != ".document_data" }
            ?.sortedBy { it.name.lowercase() }
            ?.forEach { sub ->
                val label = "$prefix / ${sub.name}"
                out.add(label to sub)
                addSubfolders(out, sub, label)
            }
    }

    private fun pickDestination(files: List<File>, move: Boolean) {
        if (files.isEmpty()) {
            toast("Ничего не выбрано")
            return
        }
        val parents = files.mapNotNull { it.parentFile }.toSet()
        val dests = destinations(if (move && parents.size == 1) parents.first() else null, if (move) files else emptyList())
        val names = ArrayList<String>(dests.map { it.first })
        names.add("+ Новая папка…")
        names.add("+ Новая плитка…")
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(if (move) "Переместить в…" else "Копировать в…")
            .setItems(names.toTypedArray()) { _, i ->
                when {
                    i < dests.size -> transfer(files, dests[i].second, move)
                    i == dests.size -> askNewFolder { folder -> transfer(files, folder, move) }
                    else -> askNewTile({ folder -> transfer(files, folder, move) }, null)
                }
            }
            .showGlass()
    }

    private fun transfer(files: List<File>, target: File, move: Boolean) {
        Thread {
            target.mkdirs()
            var ok = 0
            for (f in files) {
                try {
                    if (move && (f.parentFile == target || (f.isDirectory && isInsideDir(target, f)))) continue
                    val dest = uniqueFile(target, f.name)
                    if (f.isDirectory) {
                        if (move) {
                            if (!f.renameTo(dest)) {
                                f.copyRecursively(dest, overwrite = false)
                                f.deleteRecursively()
                            }
                            moveFolderMeta(f, dest)
                        } else {
                            f.copyRecursively(dest, overwrite = false)
                            copyFolderMeta(f, dest)
                        }
                    } else {
                        if (move) {
                            if (!f.renameTo(dest)) {
                                f.copyTo(dest)
                                f.delete()
                            }
                            moveMeta(f, dest)
                        } else {
                            f.copyTo(dest)
                            copyMeta(f, dest)
                        }
                    }
                    ok++
                } catch (_: Exception) {
                }
            }
            runOnUiThread {
                selectMode = false
                selected.clear()
                if (screen == 2) refresh()
                toast((if (move) "Перемещено: " else "Скопировано: ") + ok)
            }
        }.start()
    }

    private fun confirmDeleteMany(files: List<File>) {
        if (files.isEmpty()) return
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Удалить выбранные?")
            .setMessage("Файлов: ${files.size}")
            .setPositiveButton("Удалить") { _, _ ->
                files.forEach { if (it.isDirectory) { deleteFolderMeta(it); it.deleteRecursively() } else { deleteMeta(it); it.delete() } }
                exitSelect()
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun refresh() {
        updateBottomBar()
        val showTiles = dir == root && query.isBlank()
        val tiles = if (showTiles) loadTiles() else emptyList()
        val tileNames = tiles.map { it.name }.toSet()

        items = (if (query.isBlank()) {
            dir.listFiles()
                ?.filter { it.name != ".document_data" }
                ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                ?: emptyList()
        } else {
            root.walkTopDown()
                .filter { it != root && it.name != ".document_data" && !it.toPath().any { part -> part.toString() == ".document_data" } }
                .filter { matchesSearch(it, query) }
                .sortedBy { it.name.lowercase() }
                .toList()
        }).filter { !(showTiles && it.isDirectory && it.name in tileNames) }

        titleView.text = if (dir == root) "My Documents" else dir.name
        backView.visibility = if (dir == root) View.GONE else View.VISIBLE

        listBox.removeAllViews()
        if (dir != root && query.isBlank()) {
            val relPath = try {
                dir.relativeTo(root).path.replace(File.separator, "  ›  ")
            } catch (_: Exception) { dir.name }
            listBox.addView(
                label("Главная  ›  $relPath", 12f, cSub).apply {
                    setPadding(dp(4), dp(2), dp(4), dp(8))
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.START
                }
            )
        }
        if (showTiles) {
            listBox.addView(sectionTitle("Быстрый доступ"))
            listBox.addView(tilesView(tiles))
            listBox.addView(sectionTitle("Документы"))
        }
        if (items.isEmpty()) {
            listBox.addView(
                label(
                    if (query.isBlank()) "Пока пусто. Нажмите «Добавить документы»." else "Ничего не найдено",
                    15f, cSub
                ).apply { setPadding(dp(4), dp(8), 0, 0) }
            )
        } else {
            val tileDir = dir != root && dir.parentFile == root &&
                query.isBlank() && loadTiles().any { it.name == dir.name }
            if (tileDir) {
                val cardItems = items.filter { kindFor(it) == "image" || kindFor(it) == "pdf" }
                val others = items.filter { kindFor(it) != "image" && kindFor(it) != "pdf" }
                if (cardItems.size == 1) {
                    listBox.addView(docCard(cardItems[0]), lp(bottom = dp(14)))
                    for (f in others) listBox.addView(buildRow(f), lp(bottom = dp(8)))
                } else if (cardItems.size > 1) {
                    listBox.addView(stackSection(cardItems), lp(bottom = dp(8)))
                    listBox.addView(sectionTitle("Все документы"))
                    for (f in items) listBox.addView(buildRow(f), lp(bottom = dp(8)))
                } else {
                    for (f in others) listBox.addView(buildRow(f), lp(bottom = dp(8)))
                }
            } else if (query.isNotBlank()) {
                showSearchResults()
            } else {
                for (f in items) listBox.addView(buildRow(f), lp(bottom = dp(8)))
            }
        }
    }

    private fun matchesSearch(file: File, text: String): Boolean {
        if (file.isDirectory) return file.name.contains(text.trim(), ignoreCase = true)

        return try {
            // Индексируем имя файла, вручную добавленный текст/заметки и все реквизиты.
            // Поиск работает по любому типу документа, а не только по PDF и изображениям.
            val searchable = StringBuilder(file.nameWithoutExtension)
            val meta = if (kindFor(file) == "requisites") loadRequisitesDoc(file) else loadMeta(file)
            searchable.append(' ').append(meta.raw)
            meta.fields.forEach { field ->
                searchable.append(' ').append(field.name)
                searchable.append(' ').append(field.value)
            }

            // Для обычных текстовых файлов дополнительно ищем внутри содержимого.
            if (kindFor(file) == "text" && file.length() <= 2L * 1024L * 1024L) {
                searchable.append(' ').append(file.readText(Charsets.UTF_8))
            }

            val haystack = searchable.toString().lowercase(Locale.ROOT)
            val words = text.trim().lowercase(Locale.ROOT)
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
            words.isNotEmpty() && words.all { haystack.contains(it) }
        } catch (_: Exception) { false }
    }

    private fun goUp() {
        dir = dir.parentFile ?: root
        refresh()
    }

    // ===================== Действия с документами =====================

    private fun showItemMenu(f: File) {
        val opts = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        if (!f.isDirectory) {
            when (kindFor(f)) {
                "image", "pdf" -> {
                    opts.add("Открыть"); acts.add { openFile(f) }
                    opts.add("Реквизиты и заметки"); acts.add { showMetadata(f) }
                }
                "text" -> {
                    opts.add("Открыть и редактировать"); acts.add { editTextFile(f) }
                    opts.add("Реквизиты и заметки"); acts.add { showMetadata(f) }
                }
                "requisites" -> {
                    opts.add("Открыть и изменить"); acts.add { editRequisitesFile(f) }
                    opts.add("Копировать всё"); acts.add { copyAllRequisites(f) }
                }
                else -> {
                    opts.add("Реквизиты и заметки"); acts.add { showMetadata(f) }
                }
            }
            opts.add("Открыть с помощью…"); acts.add { openExternal(f) }
        }
        opts.add("Переименовать"); acts.add { askRename(f) }
        opts.add("Переместить в…"); acts.add { pickDestination(listOf(f), true) }
        if (!f.isDirectory) {
            opts.add("Поделиться"); acts.add { shareFile(f) }
            opts.add("Копировать в…"); acts.add { pickDestination(listOf(f), false) }
            opts.add("Выбрать несколько"); acts.add { enterSelect(f) }
        }
        opts.add("Удалить"); acts.add { confirmDelete(f) }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(f.name)
            .setItems(opts.toTypedArray()) { _, i -> acts[i]() }
            .showGlass()
    }

    private fun askRename(f: File) {
        val ext = if (f.isDirectory) "" else f.extension
        val baseName = if (ext.isEmpty()) f.name else f.name.removeSuffix(".$ext")
        val input = EditText(this).apply {
            setText(baseName)
            setSingleLine(true)
            setTextColor(dialogText())
            setHintTextColor(Color.GRAY)
            selectAll()
        }
        val wrap = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Переименовать")
            .setMessage(if (ext.isEmpty()) null else "Расширение .$ext сохранится")
            .setView(wrap)
            .setPositiveButton("OK") { _, _ ->
                val nb = input.text.toString().trim().replace('/', '_')
                if (nb.isNotEmpty()) {
                    val newName = if (ext.isEmpty()) nb else "$nb.$ext"
                    val target = File(f.parentFile, newName)
                    when {
                        target == f -> {}
                        target.exists() -> toast("Такое имя уже есть")
                        f.renameTo(target) -> {
                            if (target.isDirectory) moveFolderMeta(f, target) else moveMeta(f, target)
                            refresh()
                        }
                        else -> toast("Не удалось переименовать")
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun askNewFolder(onCreated: ((File) -> Unit)? = null) {
        val input = EditText(this).apply {
            hint = "Название папки"
            setSingleLine(true)
            setTextColor(dialogText())
            setHintTextColor(Color.GRAY)
        }
        val wrap = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Новая папка")
            .setView(wrap)
            .setPositiveButton("Создать") { _, _ ->
                val name = input.text.toString().trim().replace('/', '_')
                if (name.isNotEmpty()) {
                    val folder = File(dir, name).apply { mkdirs() }
                    refresh()
                    onCreated?.invoke(folder)
                }
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun confirmDelete(f: File) {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Удалить?")
            .setMessage(f.name)
            .setPositiveButton("Удалить") { _, _ ->
                if (f.isDirectory) deleteFolderMeta(f) else deleteMeta(f)
                f.deleteRecursively()
                refresh()
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    // ===================== Текстовые документы и ручные реквизиты =====================

    private fun showAddMenu() {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Добавить")
            .setItems(arrayOf(
                "Загрузить документы",
                "Создать текстовый документ",
                "Создать реквизиты"
            )) { _, which ->
                when (which) {
                    0 -> pickFiles()
                    1 -> askTextDocumentName()
                    2 -> askRequisitesDocumentName()
                }
            }.showGlass()
    }

    private fun askTextDocumentName() {
        val input = EditText(this).apply {
            hint = "Название документа"
            setSingleLine(true)
            setTextColor(dialogText())
            setHintTextColor(Color.GRAY)
        }
        val wrap = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        AlertDialog.Builder(this, dialogTheme()).setTitle("Новый текстовый документ")
            .setView(wrap).setPositiveButton("Создать") { _, _ ->
                val name = input.text.toString().trim().ifBlank { "Новый документ" }
                val f = uniqueFile(dir, name.replace('/', '_') + ".txt")
                f.writeText("")
                editTextFile(f)
            }.setNegativeButton("Отмена", null).showGlass()
    }

    private fun editTextFile(file: File) {
        val title = EditText(this).apply {
            setText(file.nameWithoutExtension)
            setSingleLine(true)
            setTextColor(dialogText())
            setHintTextColor(Color.GRAY)
            textSize = 16f
        }
        val body = EditText(this).apply {
            setText(file.readText())
            hint = "Введите текст…"
            gravity = Gravity.TOP or Gravity.START
            minLines = 12
            setTextColor(dialogText())
            setHintTextColor(Color.GRAY)
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
            addView(title, lp(bottom = dp(10)))
            addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(330)))
        }
        AlertDialog.Builder(this, dialogTheme()).setTitle("Текстовый документ")
            .setView(content)
            .setPositiveButton("Сохранить") { _, _ ->
                val newName = title.text.toString().trim().ifBlank { file.nameWithoutExtension }
                    .replace('/', '_')
                val target = File(file.parentFile, "$newName.txt")
                if (target != file && target.exists()) {
                    toast("Документ с таким названием уже существует")
                } else {
                    if (target != file && file.renameTo(target)) {
                        moveMeta(file, target)
                    }
                    target.writeText(body.text.toString())
                    refresh()
                    toast("Сохранено")
                }
            }.setNegativeButton("Закрыть", null).showGlass()
    }

    private fun metadataFile(document: File): File {
        val folder = File(root, ".document_data").apply { mkdirs() }
        val key = MessageDigest.getInstance("SHA-256").digest(document.absolutePath.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(folder, "$key.properties")
    }

    private data class MetaField(var name: String, var value: String)
    private data class DocMeta(var raw: String = "", val fields: MutableList<MetaField> = mutableListOf())

    private fun loadMeta(document: File): DocMeta {
        val p = Properties()
        val mf = metadataFile(document)
        if (mf.exists()) try { mf.inputStream().use { p.load(it) } } catch (_: Exception) {}
        val result = DocMeta(raw = p.getProperty("raw", ""))
        val count = p.getProperty("count", "0").toIntOrNull() ?: 0
        for (i in 0 until count) result.fields.add(MetaField(p.getProperty("n$i", "Поле"), p.getProperty("v$i", "")))
        return result
    }

    private fun saveMeta(document: File, meta: DocMeta) {
        val p = Properties()
        p.setProperty("raw", meta.raw)
        p.setProperty("count", meta.fields.size.toString())
        meta.fields.forEachIndexed { i, field -> p.setProperty("n$i", field.name); p.setProperty("v$i", field.value) }
        metadataFile(document).outputStream().use { p.store(it, "My Documents metadata") }
    }

    private fun moveMeta(oldFile: File, newFile: File) {
        try {
            val oldMf = metadataFile(oldFile)
            val newMf = metadataFile(newFile)
            if (oldMf.exists()) {
                if (newMf.exists()) newMf.delete()
                if (!oldMf.renameTo(newMf)) {
                    oldMf.copyTo(newMf, overwrite = true)
                    oldMf.delete()
                }
            }
        } catch (_: Exception) {}
    }

    private fun copyMeta(src: File, dst: File) {
        try {
            val srcMf = metadataFile(src)
            if (srcMf.exists()) srcMf.copyTo(metadataFile(dst), overwrite = true)
        } catch (_: Exception) {}
    }

    private fun deleteMeta(file: File) {
        try {
            metadataFile(file).delete()
        } catch (_: Exception) {}
    }

    private fun moveFolderMeta(oldDir: File, newDir: File) {
        try {
            val oldPrefix = oldDir.absolutePath + File.separator
            val newPrefix = newDir.absolutePath + File.separator
            val folder = File(root, ".document_data")
            if (!folder.exists()) return
            // Если переименованы файлы внутри папки, пересчитываем хэш пути для каждого файла
            newDir.walkTopDown().filter { it.isFile }.forEach { newFile ->
                val rel = newFile.absolutePath.removePrefix(newPrefix)
                val oldFile = File(oldPrefix + rel)
                moveMeta(oldFile, newFile)
            }
        } catch (_: Exception) {}
    }

    private fun copyFolderMeta(oldDir: File, newDir: File) {
        try {
            val oldPrefix = oldDir.absolutePath + File.separator
            val newPrefix = newDir.absolutePath + File.separator
            newDir.walkTopDown().filter { it.isFile }.forEach { newFile ->
                val rel = newFile.absolutePath.removePrefix(newPrefix)
                val oldFile = File(oldPrefix + rel)
                copyMeta(oldFile, newFile)
            }
        } catch (_: Exception) {}
    }

    private fun deleteFolderMeta(targetDir: File) {
        try {
            targetDir.walkTopDown().filter { it.isFile }.forEach { deleteMeta(it) }
        } catch (_: Exception) {}
    }

    private fun pluralFields(n: Int): String {
        val m100 = n % 100
        val m10 = n % 10
        return if (m100 in 11..14) "полей" else when (m10) {
            1 -> "поле"
            2, 3, 4 -> "поля"
            else -> "полей"
        }
    }

    private fun loadRequisitesDoc(file: File): DocMeta {
        return try {
            val rawJson = file.readText(Charsets.UTF_8)
            if (rawJson.isBlank()) return DocMeta()
            val obj = JSONObject(rawJson)
            val note = obj.optString("note", "")
            val arr = obj.optJSONArray("fields") ?: JSONArray()
            val fields = mutableListOf<MetaField>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val n = item.optString("name", "").trim()
                val v = item.optString("value", "")
                if (n.isNotEmpty() || v.isNotEmpty()) fields.add(MetaField(n.ifEmpty { "Поле" }, v))
            }
            DocMeta(raw = note, fields = fields)
        } catch (_: Exception) {
            DocMeta()
        }
    }

    private fun saveRequisitesDoc(file: File, meta: DocMeta) {
        val arr = JSONArray()
        meta.fields.forEach { field ->
            arr.put(JSONObject().apply {
                put("name", field.name)
                put("value", field.value)
            })
        }
        val obj = JSONObject().apply {
            put("version", 1)
            put("note", meta.raw)
            put("fields", arr)
        }
        file.writeText(obj.toString(2), Charsets.UTF_8)
    }

    private fun copyAllRequisites(file: File) {
        val meta = loadRequisitesDoc(file)
        val sb = StringBuilder(file.nameWithoutExtension)
        if (meta.fields.isNotEmpty()) {
            sb.append('\n')
            meta.fields.forEach { sb.append('\n').append(it.name).append(": ").append(it.value) }
        }
        if (meta.raw.isNotBlank()) {
            sb.append("\n\n").append(meta.raw)
        }
        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(file.nameWithoutExtension, sb.toString()))
        toast("Все реквизиты скопированы")
    }

    private fun askRequisitesDocumentName() {
        val input = EditText(this).apply {
            hint = "Например: Банк, Компания, Wi-Fi"
            setSingleLine(true)
            setTextColor(dialogText())
            setHintTextColor(Color.GRAY)
        }
        val wrap = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Новые реквизиты")
            .setView(wrap)
            .setPositiveButton("Создать") { _, _ ->
                val name = input.text.toString().trim().ifBlank { "Реквизиты" }
                val f = uniqueFile(dir, name.replace('/', '_') + ".mdreq")
                saveRequisitesDoc(f, DocMeta())
                editRequisitesFile(f)
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun editRequisitesFile(file: File) {
        val meta = loadRequisitesDoc(file)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(6))
        }
        val titleInput = EditText(this).apply {
            setText(file.nameWithoutExtension)
            hint = "Название заметки с реквизитами"
            setSingleLine(true)
            setTextColor(dialogText())
            setHintTextColor(Color.GRAY)
            textSize = 16f
        }
        panel.addView(label("Название", 12f, cSub, true))
        panel.addView(titleInput, lp(bottom = dp(10)))

        val presetLabels = listOf("ID / Номер", "Налог. номер", "IBAN", "BIC / SWIFT", "Счёт", "Карта", "Телефон", "Адрес", "Договор")
        val presetsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val presetsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val fieldsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun renderFields() {
            fieldsBox.removeAllViews()
            if (meta.fields.isEmpty()) {
                fieldsBox.addView(
                    label("Пока нет полей. Нажмите «+ Поле» или выберите шаблон выше.", 13f, cSub)
                        .apply { setPadding(0, dp(6), 0, dp(8)) }
                )
            }
            meta.fields.forEachIndexed { index, field ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(cSurface, cBorder, 10)
                    setPadding(dp(12), dp(8), dp(8), dp(8))
                }
                val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                col.addView(label(field.name, 12f, cSub, true))
                col.addView(label(field.value, 15f, cText).apply { maxLines = 4 })
                col.setOnClickListener { copyMetaValue(field.name, field.value) }
                card.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                card.addView(iconButton("copy", 36, cPrimary) { copyMetaValue(field.name, field.value) })
                card.addView(label("Изм.", 11.5f, cPrimary, true).apply {
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                    setOnClickListener {
                        editStandaloneReqField(file, meta, index, null) { renderFields(); refresh() }
                    }
                })
                card.addView(label("Удал.", 11.5f, 0xFFE05252.toInt(), true).apply {
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                    setOnClickListener {
                        meta.fields.removeAt(index)
                        saveRequisitesDoc(file, meta)
                        renderFields()
                        refresh()
                    }
                })
                fieldsBox.addView(card, lp(bottom = dp(6)))
            }
        }

        for (preset in presetLabels) {
            presetsRow.addView(
                label("+ $preset", 12f, cPrimary, true).apply {
                    background = roundedRipple(cSurface, cBorder, 14)
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    setOnClickListener {
                        editStandaloneReqField(file, meta, -1, preset) { renderFields(); refresh() }
                    }
                    applyPressScale(0.94f)
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
            )
        }
        presetsScroll.addView(presetsRow)
        panel.addView(label("Быстро добавить поле", 12f, cSub, true), lp(bottom = dp(6)))
        panel.addView(presetsScroll, lp(bottom = dp(12)))

        panel.addView(label("Поля реквизитов", 13f, cText, true), lp(bottom = dp(6)))
        renderFields()
        panel.addView(fieldsBox)

        panel.addView(label("Полезная заметка", 13f, cText, true).apply { setPadding(0, dp(12), 0, dp(6)) })
        val noteInput = EditText(this).apply {
            setText(meta.raw)
            hint = "Дополнительные пояснения, часы работы, контакты…"
            minLines = 3
            maxLines = 8
            gravity = Gravity.TOP or Gravity.START
            setTextColor(dialogText())
            setHintTextColor(Color.GRAY)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        panel.addView(noteInput, lp(bottom = dp(8)))

        val scroll = ScrollView(this).apply { addView(panel) }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Реквизиты")
            .setView(scroll)
            .setNeutralButton("+ Поле", null)
            .setPositiveButton("Сохранить", null)
            .setNegativeButton("Копировать всё", null)
            .create().also { dlg ->
                dlg.setOnShowListener {
                    dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        meta.raw = noteInput.text.toString()
                        saveRequisitesDoc(file, meta)
                        editStandaloneReqField(file, meta, -1, null) { renderFields(); refresh() }
                    }
                    dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                        meta.raw = noteInput.text.toString()
                        saveRequisitesDoc(file, meta)
                        copyAllRequisites(file)
                    }
                    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        meta.raw = noteInput.text.toString()
                        val newName = titleInput.text.toString().trim().ifBlank { file.nameWithoutExtension }
                            .replace('/', '_')
                        val target = File(file.parentFile, "$newName.mdreq")
                        if (target != file && target.exists()) {
                            toast("Заметка с таким названием уже существует")
                        } else {
                            if (target != file && file.renameTo(target)) {
                                moveMeta(file, target)
                            }
                            saveRequisitesDoc(target, meta)
                            dlg.dismiss()
                            refresh()
                            toast("Сохранено")
                        }
                    }
                }
                dlg.show()
                dlg.window?.setBackgroundDrawable(rounded(cDialog, cBorder, 18))
            }
    }

    private fun editStandaloneReqField(
        file: File,
        meta: DocMeta,
        index: Int,
        presetName: String?,
        onChanged: () -> Unit
    ) {
        val old = meta.fields.getOrNull(index)
        val name = EditText(this).apply {
            hint = "Название (например, IBAN, Номер счёта)"
            setText(old?.name ?: presetName ?: "")
            setTextColor(dialogText())
            setHintTextColor(if (dark) 0xFFB8B8B8.toInt() else 0xFF777777.toInt())
            textSize = 16f
        }
        val value = EditText(this).apply {
            hint = "Значение"
            setText(old?.value ?: "")
            setTextColor(dialogText())
            setHintTextColor(if (dark) 0xFFB8B8B8.toInt() else 0xFF777777.toInt())
            textSize = 16f
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(name)
            addView(value, lp(top = dp(8)))
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(if (old == null) "Новое поле" else "Изменить поле")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val n = name.text.toString().trim()
                val v = value.text.toString().trim()
                if (n.isNotEmpty()) {
                    if (old == null) meta.fields.add(MetaField(n, v)) else { old.name = n; old.value = v }
                    saveRequisitesDoc(file, meta)
                    onChanged()
                }
            }
            .setNegativeButton("Отмена", null)
            .showGlass()
    }

    private fun showMetadata(document: File) {
        val meta = loadMeta(document)
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(4)) }
        val scroll = ScrollView(this)
        val fieldsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun renderFields() {
            fieldsBox.removeAllViews()
            if (meta.fields.isEmpty()) fieldsBox.addView(label("Пока нет записей. Добавь реквизиты вручную.", 13f, cSub).apply { setPadding(0, dp(8), 0, dp(8) ) })
            meta.fields.forEachIndexed { index, field ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                text.addView(label(field.name, 12f, cSub, true))
                text.addView(label(field.value, 15f, cText).apply { maxLines = 3 })
                row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(label("Копировать", 12f, cPrimary, true).apply {
                    setPadding(dp(9), dp(10), dp(9), dp(10))
                    minimumHeight = dp(40)
                    background = rounded(cSurface, cBorder, 8)
                    setOnClickListener {
                        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(field.name, field.value)); toast("Скопировано")
                    }
                })
                row.addView(label("Изменить", 11f, cPrimary, true).apply {
                    setPadding(dp(5), dp(8), dp(5), dp(8))
                    setOnClickListener { editMetaField(document, meta, index) { renderFields() } }
                })
                row.addView(label("Удалить", 11f, 0xFFE05252.toInt(), true).apply {
                    setPadding(dp(5), dp(8), dp(5), dp(8))
                    setOnClickListener { meta.fields.removeAt(index); saveMeta(document, meta); renderFields(); refresh() }
                })
                fieldsBox.addView(row, lp(bottom = dp(8)))
                fieldsBox.addView(View(this).apply { setBackgroundColor(cBorder) }, LinearLayout.LayoutParams(-1, dp(1)))
            }
        }
        renderFields()
        panel.addView(label("Реквизиты и заметки", 17f, cText, true).apply { setPadding(0, 0, 0, dp(8)) })
        panel.addView(fieldsBox)
        panel.addView(label("Текст и заметка", 14f, cText, true).apply { setPadding(0, dp(14), 0, dp(6)) })
        val raw = EditText(this).apply {
            setText(meta.raw); hint = "Добавьте текст или заметку вручную"
            minLines = 3; maxLines = 7; gravity = Gravity.TOP
            setTextColor(dialogText()); setHintTextColor(Color.GRAY)
        }
        panel.addView(raw, lp(bottom = dp(8)))
        panel.addView(label("Можно исправлять и удалять поля. Оригинальный файл при этом не меняется. Текст и реквизиты сохраняются отдельно.", 12f, cSub))
        scroll.addView(panel)
        AlertDialog.Builder(this, dialogTheme()).setTitle(document.name).setView(scroll)
            .setNeutralButton("+ Добавить поле", null)
            .setPositiveButton("Сохранить", null).setNegativeButton("Закрыть", null)
            .create().also { dlg ->
                dlg.setOnShowListener {
                    dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        meta.raw = raw.text.toString()
                        saveMeta(document, meta)
                        editMetaField(document, meta, -1) { renderFields(); refresh() }
                    }
                    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        meta.raw = raw.text.toString()
                        saveMeta(document, meta)
                        dlg.dismiss()
                        refresh()
                        toast("Сохранено")
                    }
                }
                dlg.show()
                dlg.window?.setBackgroundDrawable(rounded(cDialog, cBorder, 18))
            }
    }

    private fun editMetaField(document: File, meta: DocMeta, index: Int, onChanged: () -> Unit) {
        val old = meta.fields.getOrNull(index)
        val name = EditText(this).apply {
            hint = "Название поля (например, Номер документа)"
            setText(old?.name ?: "")
            setTextColor(dialogText())
            setHintTextColor(if (dark) 0xFFB8B8B8.toInt() else 0xFF777777.toInt())
            textSize = 16f
        }
        val value = EditText(this).apply {
            hint = "Значение"
            setText(old?.value ?: "")
            setTextColor(dialogText())
            setHintTextColor(if (dark) 0xFFB8B8B8.toInt() else 0xFF777777.toInt())
            textSize = 16f
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0); addView(name); addView(value) }
        AlertDialog.Builder(this, dialogTheme()).setTitle(if (old == null) "Новое поле" else "Изменить поле")
            .setView(box).setPositiveButton("Сохранить") { _, _ ->
                val n = name.text.toString().trim(); val v = value.text.toString().trim()
                if (n.isNotEmpty()) {
                    if (old == null) meta.fields.add(MetaField(n, v)) else { old.name = n; old.value = v }
                    saveMeta(document, meta); onChanged()
                }
            }.setNegativeButton("Отмена", null).showGlass()
    }

    private fun pickFiles() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(i, REQUEST_IMPORT_FILES)
    }

    private fun importAll(uris: List<Uri>, text: String?, target: File) {
        Thread {
            var ok = 0
            for (u in uris) {
                try { copyIn(u, target); ok++ } catch (e: Exception) { }
            }
            if (text != null) {
                try { saveText(text, target); ok++ } catch (e: Exception) { }
            }
            runOnUiThread {
                if (screen == 2) refresh()
                toast("Добавлено: $ok")
            }
        }.start()
    }

    // ----- Приём файлов из других приложений -----

    @Suppress("DEPRECATION")
    private fun parseShare(i: Intent?) {
        if (i == null) return
        when (i.action) {
            Intent.ACTION_SEND -> {
                val u = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (u != null) pending.add(u)
                else i.getStringExtra(Intent.EXTRA_TEXT)?.let { pendingText = it }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { pending.addAll(it) }
            }
        }
    }

    private fun handlePendingShare() {
        if (pending.isEmpty() && pendingText == null) return
        if (shareDialogShown) return
        shareDialogShown = true
        val opts = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        opts.add("Как обычный документ")
        acts.add { finishShare(root) }
        val tiles = loadTiles()
        val tileNames = tiles.map { it.name }.toSet()
        for (t in tiles) {
            opts.add("В плитку: " + t.name)
            acts.add { finishShare(File(root, t.name).apply { mkdirs() }) }
        }
        root.listFiles()
            ?.filter { it.isDirectory && it.name != ".document_data" && it.name !in tileNames }
            ?.sortedBy { it.name.lowercase() }
            ?.forEach { folder ->
                opts.add("В папку: " + folder.name)
                acts.add { finishShare(folder) }
            }
        opts.add("Создать новую плитку…")
        acts.add {
            askNewTile(
                { folder -> finishShare(folder) },
                {
                    shareDialogShown = false
                    handlePendingShare()
                }
            )
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Куда добавить?")
            .setCancelable(false)
            .setItems(opts.toTypedArray()) { _, i -> acts[i]() }
            .setNegativeButton("Отмена") { _, _ -> discardShare() }
            .showGlass()
    }

    private fun finishShare(target: File) {
        val uris = ArrayList(pending)
        val text = pendingText
        pending.clear()
        pendingText = null
        shareDialogShown = false
        importAll(uris, text, target)
    }

    private fun discardShare() {
        pending.clear()
        pendingText = null
        shareDialogShown = false
    }

    private fun saveText(text: String, folder: File) {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.getDefault()).format(Date())
        uniqueFile(folder, "Текст $stamp.txt").writeText(text)
    }

    private fun uniqueFile(folder: File, name: String): File {
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var target = File(folder, name)
        var n = 1
        while (target.exists()) {
            target = File(folder, if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext")
            n++
        }
        return target
    }

    private fun copyIn(uri: Uri, folder: File) {
        var name = "file"
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: "file"
        }
        name = name.replace('/', '_')
        if (!name.contains('.')) {
            val t = contentResolver.getType(uri)
            val e = if (t != null) MimeTypeMap.getSingleton().getExtensionFromMimeType(t) else null
            if (e != null) name = "$name.$e"
        }
        val target = uniqueFile(folder, name)
        contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { out -> input.copyTo(out) }
        }
    }

    // ----- Открыть и поделиться -----

    private fun uriFor(f: File): Uri {
        val rel = f.relativeTo(root).path
        return Uri.Builder()
            .scheme("content")
            .authority("com.my.documents.provider")
            .path("/$rel")
            .build()
    }

    private fun mimeOf(f: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"

    private fun openFile(f: File) {
        when (kindFor(f)) {
            "image" -> viewImage(f)
            "pdf" -> viewPdf(f)
            "text" -> editTextFile(f)
            "requisites" -> editRequisitesFile(f)
            else -> openExternal(f)
        }
    }

    private fun openExternal(f: File) {
        val uri = uriFor(f)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeOf(f))
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, "Открыть с помощью"))
        } catch (e: Exception) {
            toast("Нет приложения для открытия этого файла")
        }
    }

    private fun shareFile(f: File) {
        val uri = uriFor(f)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeOf(f)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, "Поделиться"))
        } catch (e: Exception) {
            toast("Не удалось поделиться")
        }
    }

    // ===================== Вспомогательное =====================

    private fun centered(v: TextView): TextView {
        v.gravity = Gravity.CENTER
        v.textAlignment = View.TEXT_ALIGNMENT_CENTER
        return v
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun dialogText() = if (dark) Color.WHITE else Color.BLACK

    private fun dialogTheme() =
        if (dark) android.R.style.Theme_DeviceDefault_Dialog_Alert
        else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun lp(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = top; bottomMargin = bottom }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = t
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun rounded(fill: Int, stroke: Int?, radius: Int = 8): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun rippleColor(onPrimary: Boolean = false): Int = when {
        onPrimary -> 0x38FFFFFF
        dark -> 0x265CE1E6
        else -> 0x181A6DFF
    }

    private fun roundedRipple(
        fill: Int,
        stroke: Int?,
        radius: Int = 12,
        onPrimary: Boolean = false
    ): RippleDrawable {
        val content = rounded(fill, stroke, radius)
        val mask = rounded(Color.WHITE, null, radius)
        return RippleDrawable(ColorStateList.valueOf(rippleColor(onPrimary)), content, mask)
    }

    private fun circleRipple(): RippleDrawable {
        val mask = ShapeDrawable(OvalShape()).apply { paint.color = Color.WHITE }
        return RippleDrawable(ColorStateList.valueOf(rippleColor()), null, mask)
    }

    /** Плавное тактильное нажатие без перехвата кликов и долгого нажатия. */
    private fun View.applyPressScale(downScale: Float = 0.96f) {
        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate().scaleX(downScale).scaleY(downScale).setDuration(85).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
                }
            }
            false
        }
    }

    private fun formatSize(b: Long): String = when {
        b < 1024 -> "$b Б"
        b < 1024 * 1024 -> "${b / 1024} КБ"
        else -> String.format(Locale.getDefault(), "%.1f МБ", b / 1048576.0)
    }

    private fun formatDate(ms: Long): String =
        SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(ms))
}
