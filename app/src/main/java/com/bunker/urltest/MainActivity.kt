package com.bunker.urltest

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

class MainActivity : AppCompatActivity() {

    data class LaunchableApp(val packageName: String, val label: String)
    data class PresetService(val name: String, val url: String)

    private lateinit var summary: TextView
    private lateinit var results: LinearLayout
    private lateinit var appsResults: LinearLayout
    private lateinit var checkButton: Button

    private var monitoring = true
    private var monitoringJob: Job? = null
    private val rows = mutableMapOf<String, TextView>()
    private val appStatusViews = mutableMapOf<String, TextView>()

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            summary.visibility = View.VISIBLE
            summary.text = "Разрешение на уведомления не выдано. Мониторинг в фоне может быть ограничен."
        }
    }

    private val popularServices = listOf(
        PresetService("YouTube", "https://www.youtube.com/"),
        PresetService("Telegram", "https://telegram.org/"),
        PresetService("Instagram", "https://www.instagram.com/"),
        PresetService("Discord", "https://discord.com/"),
        PresetService("ChatGPT", "https://chatgpt.com/"),
        PresetService("Steam", "https://store.steampowered.com/"),
        PresetService("TikTok", "https://www.tiktok.com/"),
        PresetService("Spotify", "https://www.spotify.com/"),
        PresetService("X / Twitter", "https://x.com/"),
        PresetService("WhatsApp", "https://www.whatsapp.com/"),
        PresetService("Facebook", "https://www.facebook.com/"),
        PresetService("Reddit", "https://www.reddit.com/"),
        PresetService("Netflix", "https://www.netflix.com/"),
        PresetService("Twitch", "https://www.twitch.tv/"),
        PresetService("VK", "https://vk.com/"),
        PresetService("Google", "https://www.google.com/"),
        PresetService("Yandex", "https://yandex.ru/")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        lifecycleScope.launch {
            val update = ReleaseUpdateChecker.check(this@MainActivity) ?: return@launch
            if (isFinishing || isDestroyed) return@launch
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Доступно обновление v${update.version}")
                .setMessage(update.notes.ifBlank { "Вышла новая версия Bunker URL Test." })
                .setNegativeButton("ПОЗЖЕ") { _, _ ->
                    ReleaseUpdateChecker.dismiss(this@MainActivity, update.version)
                }
                .setPositiveButton("СКАЧАТЬ APK") { _, _ ->
                    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(update.releaseUrl)))
                }
                .show()
        }

        val container = findViewById<LinearLayout>(R.id.mainContentContainer)
        ViewCompat.setOnApplyWindowInsetsListener(container) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val sidePadding = resources.getDimensionPixelSize(R.dimen.bunker_screen_padding)
            val basePaddingBottom = resources.getDimensionPixelSize(R.dimen.bunker_space_xxl)
            view.setPadding(
                sidePadding + bars.left,
                bars.top + 16,
                sidePadding + bars.right,
                basePaddingBottom + bars.bottom
            )
            insets
        }

        summary = findViewById(R.id.summary)
        results = findViewById(R.id.results)
        appsResults = findViewById(R.id.appsResults)
        checkButton = findViewById(R.id.checkButton)

        findViewById<Button>(R.id.appsButton).setOnClickListener {
            showInstalledAppsPicker()
        }
        findViewById<Button>(R.id.customButton).setOnClickListener {
            showAddServiceMenu()
        }
        findViewById<Button>(R.id.restoreButton).setOnClickListener {
            confirmRestoreBuiltIns()
        }
        findViewById<Button>(R.id.auditButton).setOnClickListener {
            auditConfiguredAddresses()
        }
        findViewById<Button>(R.id.historyButton).setOnClickListener {
            showHistoryDialog()
        }
        val alertsButton = findViewById<Button>(R.id.alertsButton)
        refreshAlertsButton(alertsButton)
        alertsButton.setOnClickListener {
            val enabled = !MonitorAlertPreferences.isEnabled(this)
            MonitorAlertPreferences.setEnabled(this, enabled)
            refreshAlertsButton(alertsButton)
            summary.visibility = View.VISIBLE
            summary.text = if (enabled) {
                "Уведомления о пропадании и восстановлении связи включены."
            } else {
                "Уведомления о смене доступности отключены."
            }
        }
        checkButton.setOnClickListener {
            toggleMonitoring()
        }
        monitoring = UrlTestMonitorService.isMonitoring(this)
        updateCheckButton()

        renderSelectedApps()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

    }

    override fun onStart() {
        super.onStart()
        syncMonitoringState()
        UrlTestMonitorService.stop(this)
        if (monitoring) startMonitoring()
    }

    override fun onResume() {
        super.onResume()
        syncMonitoringState()
    }

    override fun onStop() {
        monitoringJob?.cancel()
        monitoringJob = null
        if (monitoring) {
            UrlTestMonitorService.start(this)
        } else {
            UrlTestMonitorService.stop(this)
        }
        super.onStop()
    }

    private fun syncMonitoringState() {
        val active = UrlTestMonitorService.isMonitoring(this)
        if (active == monitoring) return
        monitoring = active
        updateCheckButton()
        if (active) {
            UrlTestMonitorService.stop(this)
            startMonitoring()
        } else {
            monitoringJob?.cancel()
            monitoringJob = null
            UrlTestMonitorService.stop(this)
        }
    }

    private fun updateCheckButton() {
        if (monitoring) {
            checkButton.text = "ОСТАНОВИТЬ ПРОВЕРКУ"
            checkButton.setBackgroundResource(R.drawable.bunker_button_primary)
        } else {
            checkButton.text = "ЗАПУСТИТЬ ПРОВЕРКУ"
            checkButton.setBackgroundResource(R.drawable.bunker_button_secondary)
        }
    }

    private fun installedLaunchableApps(): List<LaunchableApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = packageManager.queryIntentActivities(intent, 0)
        val apps = mutableListOf<LaunchableApp>()
        val seen = HashSet<String>()

        for (info in activities) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (!seen.add(pkg)) continue

            val label = try {
                info.loadLabel(packageManager).toString()
            } catch (_: Throwable) {
                info.activityInfo?.nonLocalizedLabel?.toString() ?: pkg
            }
            apps.add(LaunchableApp(pkg, label))
        }

        return apps.sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    private fun showInstalledAppsPicker() {
        val apps = installedLaunchableApps()
        if (apps.isEmpty()) {
            summary.visibility = View.VISIBLE
            summary.text = "Не удалось получить список приложений"
            return
        }

        val prefs = getSharedPreferences("selected_apps", Context.MODE_PRIVATE)
        val selected = prefs.getStringSet("packages", emptySet())?.toMutableSet() ?: mutableSetOf()

        val dialogView = layoutInflater.inflate(R.layout.dialog_app_picker, null)
        val recyclerView: RecyclerView = dialogView.findViewById(R.id.appsRecyclerView)
        val searchInput: EditText = dialogView.findViewById(R.id.searchEditText)
        val btnSelectAll: TextView = dialogView.findViewById(R.id.btnSelectAll)
        val btnClearAll: TextView = dialogView.findViewById(R.id.btnClearAll)
        val btnCancel: Button = dialogView.findViewById(R.id.btnDialogCancel)
        val btnSave: Button = dialogView.findViewById(R.id.btnDialogSave)

        recyclerView.layoutManager = LinearLayoutManager(this)
        val adapter = AppPickerAdapter(apps, selected)
        recyclerView.adapter = adapter

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                adapter.filter(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnSelectAll.setOnClickListener { adapter.selectAll() }
        btnClearAll.setOnClickListener { adapter.clearAll() }
        btnCancel.setOnClickListener { dialog.dismiss() }

        btnSave.setOnClickListener {
            prefs.edit().putStringSet("packages", selected).apply()
            renderSelectedApps()
            lifecycleScope.launch {
                checkSelectedApps()
            }
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun renderSelectedApps() {
        appsResults.removeAllViews()
        appStatusViews.clear()

        val prefs = getSharedPreferences("selected_apps", Context.MODE_PRIVATE)
        val selected = prefs.getStringSet("packages", emptySet()) ?: emptySet()
        val installed = installedLaunchableApps().associateBy { it.packageName }

        if (selected.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "Приложения не выбраны"
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.bunker_text_muted))
                setPadding(12, 12, 12, 12)
            }
            appsResults.addView(emptyTv)
            return
        }

        for (pkg in selected.sorted()) {
            val app = installed[pkg]
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(14, 12, 8, 12)
                setBackgroundResource(R.drawable.bunker_row)
            }

            val textContainer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f)
            }

            val titleTv = TextView(this).apply {
                text = app?.label ?: pkg
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.bunker_text))
            }
            val statusTv = TextView(this).apply {
                text = if (app == null) "ПРИЛОЖЕНИЕ НЕ НАЙДЕНО" else "ОЖИДАЕТ ПРОВЕРКИ СЕТИ"
                textSize = 12f
                setPadding(0, 5, 0, 0)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.bunker_text_secondary))
            }

            textContainer.addView(titleTv)
            textContainer.addView(statusTv)
            row.addView(textContainer)

            val deleteBtn = createDeleteButton {
                val updated = selected.toMutableSet().apply { remove(pkg) }
                prefs.edit().putStringSet("packages", updated).apply()
                renderSelectedApps()
                startMonitoring()
            }
            row.addView(deleteBtn)

            val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 8
            }
            appsResults.addView(row, params)
            appStatusViews[pkg] = statusTv
        }
    }

    private fun createDeleteButton(onDelete: () -> Unit): TextView {
        return TextView(this).apply {
            text = "🗑"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.bunker_red))
            setPadding(12, 8, 12, 8)
            minWidth = 44
            minHeight = 44
            contentDescription = "Удалить из списка"
            setOnClickListener { onDelete() }
        }
    }

    private fun syncRows(targets: List<Triple<String, String, String>>) {
        val currentKeys = rows.keys.toList()
        val newKeys = targets.map { it.first }
        if (currentKeys == newKeys && results.childCount > 0) {
            return
        }

        results.removeAllViews()
        rows.clear()

        for (target in targets) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(12, 10, 8, 10)
                setBackgroundResource(R.drawable.bunker_row)
            }

            val statusTv = TextView(this).apply {
                text = "◌  ${target.second}\nПроверка…"
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.bunker_text_secondary))
                setPadding(10, 8, 8, 8)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f)
            }
            rows[target.first] = statusTv
            row.addView(statusTv)

            if (target.first.startsWith("custom_")) {
                val customId = target.first.removePrefix("custom_")
                row.addView(createDeleteButton {
                    CustomServiceStore.remove(this, customId)
                    startMonitoring()
                })
            }

            val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 8
            }
            results.addView(row, params)
        }
    }

    private fun updateTargetRow(result: CheckResult) {
        val view = rows[result.id] ?: return
        val dot = if (result.available) "🟢" else "🔴"
        view.text = "$dot  ${result.title}\n${result.label}"
        val colorRes = if (result.available) R.color.bunker_success else R.color.bunker_error
        view.setTextColor(ContextCompat.getColor(this@MainActivity, colorRes))
    }

    private fun startMonitoring() {
        monitoringJob?.cancel()
        monitoringJob = lifecycleScope.launch {
            while (isActive && monitoring) {
                val targets = UrlChecker.targets(this@MainActivity)
                syncRows(targets)

                val resultsList = UrlChecker.checkAll(targets)
                withContext(Dispatchers.IO) {
                    AvailabilityHistoryStore.record(this@MainActivity, resultsList)
                }
                resultsList.forEach { result ->
                    updateTargetRow(result)
                }
                UrlTestWidget.render(this@MainActivity, resultsList)

                checkSelectedApps()
                delay(15_000)
            }
        }
    }

    private fun refreshAlertsButton(button: Button) {
        button.text = if (MonitorAlertPreferences.isEnabled(this)) {
            "🔔  УВЕДОМЛЕНИЯ: ВКЛЮЧЕНЫ"
        } else {
            "🔕  УВЕДОМЛЕНИЯ: ВЫКЛЮЧЕНЫ"
        }
    }

    private fun shareText(title: String, text: String) {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(share, title))
    }

    private fun showHistoryDialog() {
        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                AvailabilityHistoryStore.buildReport(this@MainActivity)
            }
            if (isFinishing || isDestroyed) return@launch
            AlertDialog.Builder(this@MainActivity)
                .setTitle("ИСТОРИЯ ДОСТУПНОСТИ · 24 ЧАСА")
                .setMessage(report)
                .setPositiveButton("ЗАКРЫТЬ", null)
                .setNeutralButton("ПОДЕЛИТЬСЯ") { _, _ ->
                    shareText("История доступности Bunker URL Test", report)
                }
                .setNegativeButton("ОЧИСТИТЬ") { _, _ ->
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("ОЧИСТИТЬ ИСТОРИЮ?")
                        .setMessage("Все локальные записи доступности будут удалены.")
                        .setNegativeButton("ОТМЕНА", null)
                        .setPositiveButton("УДАЛИТЬ") { _, _ ->
                            lifecycleScope.launch {
                                withContext(Dispatchers.IO) {
                                    AvailabilityHistoryStore.clear(this@MainActivity)
                                }
                                Toast.makeText(this@MainActivity, "История очищена", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .show()
                }
                .show()
        }
    }

    private suspend fun checkSelectedApps() {
        val prefs = getSharedPreferences("selected_apps", Context.MODE_PRIVATE)
        val selected = prefs.getStringSet("packages", emptySet()) ?: emptySet()
        if (selected.isEmpty()) return

        val installed = withContext(Dispatchers.IO) {
            installedLaunchableApps().associateBy { it.packageName }
        }

        coroutineScope {
            selected.map { pkg ->
                async(Dispatchers.IO) {
                    val label = installed[pkg]?.label ?: pkg
                    val appResult = withTimeoutOrNull(3000L) {
                        AppNetworkChecker.check(pkg, label)
                    } ?: AppNetworkResult(pkg, label, emptyList(), emptyList(), null, false)

                    withContext(Dispatchers.Main) {
                        val view = appStatusViews[pkg] ?: return@withContext
                        val dot = if (appResult.isAvailable) "🟢" else "🔴"
                        view.text = "$dot  ${appResult.statusText}"
                        val colorRes = if (appResult.isAvailable) R.color.bunker_success else R.color.bunker_error
                        view.setTextColor(ContextCompat.getColor(this@MainActivity, colorRes))
                    }
                }
            }
        }
    }

    private fun toggleMonitoring() {
        monitoring = !monitoring
        UrlTestMonitorService.setMonitoring(this, monitoring)
        updateCheckButton()
        if (monitoring) {
            startMonitoring()
        } else {
            monitoringJob?.cancel()
            monitoringJob = null
            UrlTestMonitorService.stop(this)
        }
    }

    private fun showAddServiceMenu() {
        AlertDialog.Builder(this)
            .setTitle("СЕРВИСЫ")
            .setItems(arrayOf("＋ Добавить сервис", "Мои добавленные сервисы", "⇩ Импорт своих сервисов из буфера")) { _, which ->
                when (which) {
                    0 -> showServiceSourceMenu(null)
                    1 -> showCustomServiceDialog()
                    2 -> importCustomServicesFromClipboard()
                }
            }
            .setNegativeButton("ЗАКРЫТЬ", null)
            .show()
    }

    private fun importCustomServicesFromClipboard() {
        val clipboard = getSystemService(ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
        val text = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        } else {
            ""
        }
        if (text.isBlank()) {
            Toast.makeText(this, "Буфер обмена пуст", Toast.LENGTH_SHORT).show()
            return
        }
        val added = CustomServiceStore.importText(this, text)
        Toast.makeText(
            this,
            if (added > 0) "Добавлено сервисов: $added" else "Новых сервисов не найдено",
            Toast.LENGTH_SHORT
        ).show()
        if (added > 0) startMonitoring()
    }

    private fun showServiceSourceMenu(replace: CustomService?) {
        AlertDialog.Builder(this)
            .setTitle(replace?.let { "ЗАМЕНИТЬ: ${it.name}" } ?: "ДОБАВИТЬ СЕРВИС")
            .setItems(arrayOf("Популярные сервисы", "Добавить адрес вручную")) { _, which ->
                when (which) {
                    0 -> showPopularServicesPicker()
                    1 -> showCustomServiceEditor(replace)
                }
            }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun showPopularServicesPicker() {
        val labels = popularServices.map { "${it.name}  •  ${it.url.removePrefix("https://").trimEnd('/')}" }.toTypedArray()
        val checked = BooleanArray(popularServices.size)

        AlertDialog.Builder(this)
            .setTitle("ПОПУЛЯРНЫЕ СЕРВИСЫ")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("ДОБАВИТЬ В МОНИТОРИНГ") { _, _ ->
                var added = 0
                for (i in checked.indices) {
                    if (checked[i]) {
                        val svc = popularServices[i]
                        if (CustomServiceStore.add(this, svc.name, svc.url) != null) {
                            added++
                        }
                    }
                }
                if (added > 0) {
                    startMonitoring()
                }
            }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun showCustomServiceDialog() {
        val services = CustomServiceStore.getAll(this)
        val labels = services.map { "${it.name}  •  ${it.url}" }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("СВОИ СЕРВИСЫ")
            .setItems(labels) { _, which ->
                showCustomServiceEditor(services[which])
            }
            .setPositiveButton("＋ ДОБАВИТЬ") { _, _ ->
                showCustomServiceEditor(null)
            }
            .setNeutralButton("ЭКСПОРТ") { _, _ ->
                val text = CustomServiceStore.exportText(this)
                if (text.isBlank()) {
                    Toast.makeText(this, "Своих сервисов пока нет", Toast.LENGTH_SHORT).show()
                } else {
                    shareText("Мои сервисы Bunker URL Test", text)
                }
            }
            .setNegativeButton("ЗАКРЫТЬ", null)
            .show()
    }

    private fun showCustomServiceEditor(service: CustomService?) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 8)
        }

        val nameInput = EditText(this).apply {
            hint = "Название (например: HDRezka)"
            isSingleLine = true
            setText(service?.name ?: "")
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.bunker_text))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.bunker_text_muted))
        }

        val urlInput = EditText(this).apply {
            hint = "https://example.com"
            isSingleLine = true
            setText(service?.url ?: "")
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.bunker_text))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.bunker_text_muted))
        }

        layout.addView(nameInput)
        layout.addView(urlInput)

        val builder = AlertDialog.Builder(this)
            .setTitle(if (service == null) "ДОБАВИТЬ СЕРВИС" else "ИЗМЕНИТЬ СЕРВИС")
            .setView(layout)
            .setPositiveButton("СОХРАНИТЬ", null)
            .setNegativeButton("ОТМЕНА", null)

        if (service != null) {
            builder.setNeutralButton("УДАЛИТЬ") { _, _ ->
                CustomServiceStore.remove(this, service.id)
                startMonitoring()
            }
        }

        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = nameInput.text.toString().trim()
                val url = urlInput.text.toString().trim()

                if (name.isBlank() || url.isBlank()) {
                    nameInput.error = "Заполните все поля"
                    return@setOnClickListener
                }

                if (!CustomServiceStore.isValidUrl(url)) {
                    urlInput.error = "Некорректный URL"
                    return@setOnClickListener
                }

                if (service == null) {
                    if (CustomServiceStore.add(this, name, url) == null) {
                        urlInput.error = "Такой сервис уже есть"
                        return@setOnClickListener
                    }
                } else if (!CustomServiceStore.update(this, service.id, name, url)) {
                    urlInput.error = "Такой сервис уже есть"
                    return@setOnClickListener
                }
                startMonitoring()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun confirmRestoreBuiltIns() {
        AlertDialog.Builder(this)
            .setTitle("ВЕРНУТЬ СТАНДАРТНЫЕ?")
            .setMessage("Все добавленные вручную сервисы будут удалены, а стандартный список сервисов восстановлен.")
            .setPositiveButton("ВЕРНУТЬ СТАНДАРТНЫЕ") { _, _ ->
                CustomServiceStore.restoreBuiltIns(this)
                startMonitoring()
            }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun auditConfiguredAddresses() {
        val targets = UrlChecker.targets(this)
        if (targets.isEmpty()) {
            summary.visibility = View.VISIBLE
            summary.text = "Нет адресов для аудита"
            return
        }

        var auditJob: Job? = null
        val progress = AlertDialog.Builder(this)
            .setTitle("АУДИТ АДРЕСОВ")
            .setMessage("Проверяю ${targets.size} адресов...")
            .setNegativeButton("СКРЫТЬ") { _, _ -> auditJob?.cancel() }
            .create()
        progress.show()

        auditJob = lifecycleScope.launch {
            var resultsList: List<CheckResult> = emptyList()
            try {
                resultsList = withContext(Dispatchers.IO) {
                    coroutineScope {
                        targets.map { target ->
                            async {
                                withTimeoutOrNull(2600L) {
                                    UrlChecker.check(target)
                                } ?: CheckResult(target.first, target.second, null, null)
                            }
                        }.awaitAll()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (progress.isShowing) progress.dismiss()
                Toast.makeText(this@MainActivity, "Не удалось выполнить аудит", Toast.LENGTH_SHORT).show()
                return@launch
            } finally {
                if (progress.isShowing) progress.dismiss()
            }
            if (isFinishing || isDestroyed) return@launch

            val available = resultsList.count { it.available }
            val blocked = resultsList.filterNot { it.available }

            val report = buildString {
                append("Доступно: $available из ${targets.size}\n\n")
                if (blocked.isNotEmpty()) {
                    append("Заблокированы или недоступны:\n")
                    for (b in blocked) {
                        append("• ${b.title}\n")
                    }
                } else {
                    append("🎉 Все настроенные сервисы отвечают!")
                }
            }

            AlertDialog.Builder(this@MainActivity)
                .setTitle("РЕЗУЛЬТАТ АУДИТА")
                .setMessage(report)
                .setPositiveButton("OK", null)
                .setNeutralButton("ПОДЕЛИТЬСЯ") { _, _ ->
                    shareText("Аудит адресов Bunker URL Test", report)
                }
                .show()
        }
    }

    override fun onDestroy() {
        monitoringJob?.cancel()
        super.onDestroy()
    }
}
