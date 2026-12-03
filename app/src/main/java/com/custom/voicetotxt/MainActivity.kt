// ===== [ 1/4 파트: 패키지, 임포트, 메인 화면 구성 ] =====
package com.custom.voicetotxt

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private var wavRecorder: WavRecorder? = null
    private var audioFile: File? = null
    private var isProcessing = false
    private var receivedText = ""

    private lateinit var statusView: TextView
    private lateinit var modelView: TextView
    private lateinit var resultEdit: EditText

    private val handler = Handler(Looper.getMainLooper())
    private val maxRecordMs = 10 * 60 * 1000L
    private val autoTimeoutRunnable = Runnable { processAudio(autoClose = true) }

    private val netWatchRunnable = object : Runnable {
        override fun run() {
            if (wavRecorder?.isRecording != true && !isProcessing && receivedText.isEmpty()) {
                checkReadyAndStart()
                if (wavRecorder?.isRecording != true) {
                    handler.postDelayed(this, 1500)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.apply {
            addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS)
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            statusBarColor = Color.WHITE
            @Suppress("DEPRECATION")
            decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            setBackgroundDrawableResource(android.R.color.white)
        }

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(36, 32, 36, 32)
        }

        val topBar = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 6, 0, 8) }
        }

        statusView = TextView(this).apply {
            text = "[ 연결확인! ]"
            textSize = 23f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
            setOnClickListener {
                if (wavRecorder?.isRecording != true && !isProcessing) checkReadyAndStart()
            }
        }

        val settingBtn = createEinkButton("설정", 13f, 20, 10).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.END or Gravity.CENTER_VERTICAL
            )
            setOnClickListener { showSettingsDialog() }
        }

        topBar.addView(statusView)
        topBar.addView(settingBtn)

        modelView = TextView(this).apply {
            text = "Model: " + getSavedModel()
            textSize = 13f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 20)
        }

        val boxBorder = GradientDrawable().apply {
            setColor(Color.WHITE)
            setStroke(2, Color.BLACK)
            cornerRadius = 16f
        }

        val scrollView = ScrollView(this).apply {
            background = boxBorder
            setPadding(26, 26, 26, 26)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { setMargins(0, 0, 0, 24) }
        }

        resultEdit = EditText(this).apply {
            setText("")
            textSize = 18f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.WHITE)
            gravity = Gravity.START or Gravity.TOP
            visibility = View.GONE
        }

        scrollView.addView(resultEdit)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val autoSaveBtn = createEinkButton("자동/저장", 15f, 26, 18).apply {
            setOnClickListener { processAudio(autoClose = true) }
        }
        val manualCheckBtn = createEinkButton("수동/확인", 15f, 26, 18).apply {
            setOnClickListener { processAudio(autoClose = false) }
        }
        val manualCloseBtn = createEinkButton("수동/닫기", 15f, 26, 18).apply {
            setOnClickListener { handleManualClose() }
        }

        btnRow.addView(autoSaveBtn)
        btnRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(16, 1) })
        btnRow.addView(manualCheckBtn)
        btnRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(16, 1) })
        btnRow.addView(manualCloseBtn)

        rootLayout.addView(topBar)
        rootLayout.addView(modelView)
        rootLayout.addView(scrollView)
        rootLayout.addView(btnRow)
        setContentView(rootLayout)

        val perms = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (perms.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            requestPermissions(perms, 100)
        } else {
            checkReadyAndStart()
            if (wavRecorder?.isRecording != true) handler.postDelayed(netWatchRunnable, 1500)
        }
    }







    // ===== [ 2/4 파트: URL·키·모델 저장 함수 및 설정창 UI 전반부 ] =====
    private fun createEinkButton(label: String, size: Float, padH: Int, padV: Int): Button {
        val border = GradientDrawable().apply {
            setColor(Color.WHITE)
            setStroke(2, Color.BLACK)
            cornerRadius = 12f
        }
        return Button(this).apply {
            text = label
            textSize = size
            setTextColor(Color.BLACK)
            background = border
            stateListAnimator = null
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(padH, padV, padH, padV)
        }
    }

    private fun getDefaultBaseUrl(): String {
        return "https://groq.com"
    }

    private fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.replace(Regex("\\s+"), "").ifEmpty { getDefaultBaseUrl() }
        return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
    }

    private fun getSavedBaseUrl(): String {
        val saved = getSharedPreferences("stt_prefs", Context.MODE_PRIVATE)
            .getString("api_base_url", getDefaultBaseUrl()) ?: getDefaultBaseUrl()
        return normalizeBaseUrl(saved)
    }

    private fun getSavedApiKey(): String {
        return (getSharedPreferences("stt_prefs", Context.MODE_PRIVATE)
            .getString("groq_api_key", "") ?: "").replace(Regex("\\s+"), "")
    }

    private fun getSavedModel(): String {
        return (getSharedPreferences("stt_prefs", Context.MODE_PRIVATE)
            .getString("groq_model", "whisper-large-v3-turbo") ?: "whisper-large-v3-turbo").trim()
    }

    private fun isNetworkConnected(): Boolean {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    private fun checkReadyAndStart() {
        if (wavRecorder?.isRecording == true || isProcessing) return
        if (!isNetworkConnected()) {
            statusView.text = "[ 연결확인! ]"
            return
        }
        if (getSavedApiKey().isEmpty()) {
            statusView.text = "[ API 입력 확인! ]"
            return
        }
        startRecording()
    }

    private fun showSettingsDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 20, 36, 12)
        }

        val urlLabel = TextView(this).apply {
            text = "API 서버 주소 (Base URL)"
            setTextColor(Color.BLACK)
            textSize = 14f
        }

        val urlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val urlInput = EditText(this).apply {
            hint = getDefaultBaseUrl()
            setText(getSavedBaseUrl())
            setTextColor(Color.BLACK)
            textSize = 13f
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val resetUrlBtn = createEinkButton("기본값", 12f, 16, 12).apply {
            setOnClickListener {
                urlInput.setText(getDefaultBaseUrl())
                urlInput.setSelection(urlInput.text.length)
            }
        }

        urlRow.addView(urlInput)
        urlRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(10, 1) })
        urlRow.addView(resetUrlBtn)

        val keyLabel = TextView(this).apply {
            text = "\nAPI Key (1회 저장 시 영구 유지)"
            setTextColor(Color.BLACK)
            textSize = 14f
        }

        val keyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        var isKeyVisible = false
        val keyInput = EditText(this).apply {
            hint = "gsk_... 또는 sk-..."
            setText(getSavedApiKey())
            setTextColor(Color.BLACK)
            transformationMethod = PasswordTransformationMethod.getInstance()
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val toggleKeyBtn = createEinkButton("보기", 13f, 18, 12).apply {
            setOnClickListener {
                isKeyVisible = !isKeyVisible
                keyInput.transformationMethod = if (isKeyVisible) null else PasswordTransformationMethod.getInstance()
                text = if (isKeyVisible) "숨기기" else "보기"
                keyInput.setSelection(keyInput.text.length)
            }
        }

        keyRow.addView(keyInput)
        keyRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(10, 1) })
        keyRow.addView(toggleKeyBtn)







                // ===== [ 3/4 파트: 설정창 UI 후반부, 연결 테스트, 녹음 시작 ] =====
        val modelLabel = TextView(this).apply {
            text = "\n음성인식 모델 선택"
            setTextColor(Color.BLACK)
            textSize = 14f
        }

        val currentModel = getSavedModel()
        val radioGroup = RadioGroup(this)
        val rbTurbo = RadioButton(this).apply {
            text = "whisper-large-v3-turbo (빠름/추천)"
            setTextColor(Color.BLACK)
            id = View.generateViewId()
        }
        val rbLarge = RadioButton(this).apply {
            text = "whisper-large-v3 (고정밀)"
            setTextColor(Color.BLACK)
            id = View.generateViewId()
        }
        val rbCustom = RadioButton(this).apply {
            text = "직접 입력 (예: whisper-1)"
            setTextColor(Color.BLACK)
            id = View.generateViewId()
        }
        radioGroup.addView(rbTurbo)
        radioGroup.addView(rbLarge)
        radioGroup.addView(rbCustom)

        val customModelInput = EditText(this).apply {
            hint = "모델명 직접 입력"
            setTextColor(Color.BLACK)
        }

        when (currentModel) {
            "whisper-large-v3-turbo" -> radioGroup.check(rbTurbo.id)
            "whisper-large-v3" -> radioGroup.check(rbLarge.id)
            else -> {
                radioGroup.check(rbCustom.id)
                customModelInput.setText(currentModel)
            }
        }

        val testResultView = TextView(this).apply {
            text = "▶ 테스트 버튼을 눌러 서버, 키, 모델을 확인하세요."
            setTextColor(Color.BLACK)
            textSize = 14f
            setPadding(0, 16, 0, 12)
        }

        val verifyBtn = createEinkButton("연결 및 모델 테스트", 14f, 24, 14).apply {
            setOnClickListener {
                val testUrl = normalizeBaseUrl(urlInput.text.toString())
                val testKey = keyInput.text.toString().replace(Regex("\\s+"), "")
                val testModel = when (radioGroup.checkedRadioButtonId) {
                    rbTurbo.id -> "whisper-large-v3-turbo"
                    rbLarge.id -> "whisper-large-v3"
                    else -> customModelInput.text.toString().trim().ifEmpty { "whisper-large-v3-turbo" }
                }
                if (!isNetworkConnected()) {
                    testResultView.text = "▶ 결과: 인터넷 연결이 끊겨 있습니다."
                    return@setOnClickListener
                }
                if (testKey.isEmpty()) {
                    testResultView.text = "▶ 결과: API Key를 먼저 입력하세요."
                    return@setOnClickListener
                }
                testResultView.text = "▶ 확인중... ($testModel)"
                Thread {
                    val res = verifyApiKeyAndModel(testUrl, testKey, testModel)
                    runOnUiThread { testResultView.text = res }
                }.start()
            }
        }

        container.addView(urlLabel)
        container.addView(urlRow)
        container.addView(keyLabel)
        container.addView(keyRow)
        container.addView(modelLabel)
        container.addView(radioGroup)
        container.addView(customModelInput)
        container.addView(testResultView)
        container.addView(verifyBtn)

        val scroll = ScrollView(this).apply { addView(container) }

        AlertDialog.Builder(this)
            .setTitle("API 및 모델 설정")
            .setView(scroll)
            .setPositiveButton("저장") { _, _ ->
                val newUrl = normalizeBaseUrl(urlInput.text.toString())
                val newKey = keyInput.text.toString().replace(Regex("\\s+"), "")
                val newModel = when (radioGroup.checkedRadioButtonId) {
                    rbTurbo.id -> "whisper-large-v3-turbo"
                    rbLarge.id -> "whisper-large-v3"
                    else -> customModelInput.text.toString().trim().ifEmpty { "whisper-large-v3-turbo" }
                }
                getSharedPreferences("stt_prefs", Context.MODE_PRIVATE).edit()
                    .putString("api_base_url", newUrl)
                    .putString("groq_api_key", newKey)
                    .putString("groq_model", newModel)
                    .apply()
                modelView.text = "Model: " + newModel
                checkReadyAndStart()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun verifyApiKeyAndModel(baseUrl: String, apiKey: String, modelName: String): String {
        return try {
            val url = URL(baseUrl + "models/" + modelName)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("Authorization", "Bearer " + apiKey)
            }
            val code = conn.responseCode
            when (code) {
                200 -> "▶ 사용 가능! ($modelName 정상)"
                401 -> "▶ 실패: API 키가 유효하지 않음 (401)"
                404 -> "▶ 실패: 경로 또는 모델명을 찾을 수 없음 (404)"
                else -> "▶ 실패: 서버 응답 오류 (HTTP $code)"
            }
        } catch (e: Exception) {
            "▶ 실패: 네트워크 오류 (${e.message})"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            checkReadyAndStart()
            if (wavRecorder?.isRecording != true) handler.postDelayed(netWatchRunnable, 1500)
        } else {
            statusView.text = "[ 기타오류! ]"
        }
    }

    private fun startRecording() {
        if (wavRecorder?.isRecording == true) return
        val file = File(cacheDir, "voice_record.wav")
        audioFile = file
        val rec = WavRecorder(file)
        if (rec.start()) {
            wavRecorder = rec
            statusView.text = "[ 녹음중.. ]"
            handler.removeCallbacks(autoTimeoutRunnable)
            handler.postDelayed(autoTimeoutRunnable, maxRecordMs)
        } else {
            statusView.text = "[ 기타오류! ]"
        }
    }








        // ===== [ 4/4 파트: WAV 전송, 텍스트 저장 및 앱 종료 ] =====
    private fun processAudio(autoClose: Boolean) {
        if (isProcessing) return
        if (!isNetworkConnected()) {
            statusView.text = "[ 연결확인! ]"
            return
        }
        val apiKey = getSavedApiKey()
        if (apiKey.isEmpty()) {
            statusView.text = "[ API 입력 확인! ]"
            return
        }

        if (wavRecorder?.isRecording == true) {
            handler.removeCallbacks(autoTimeoutRunnable)
            wavRecorder?.stop()
        } else if (receivedText.isNotEmpty()) {
            if (autoClose) {
                val edited = if (resultEdit.visibility == View.VISIBLE) resultEdit.text.toString().trim() else receivedText
                saveTextAndExit(edited.ifEmpty { receivedText })
            }
            return
        }

        val file = audioFile
        if (file == null || !file.exists() || file.length() < 500) {
            statusView.text = "[ 기타오류! ]"
            return
        }

        isProcessing = true
        statusView.text = "[ 전송중.. ]"
        val baseUrl = getSavedBaseUrl()
        val modelName = getSavedModel()

        Thread {
            try {
                val text = uploadToWhisperApi(baseUrl, file, apiKey, modelName)
                runOnUiThread {
                    isProcessing = false
                    if (text.isNotEmpty()) {
                        receivedText = text
                        statusView.text = "[ 수신 완료! ]"
                        if (autoClose) {
                            saveTextAndExit(text)
                        } else {
                            resultEdit.setText(text)
                            resultEdit.visibility = View.VISIBLE
                        }
                    } else {
                        statusView.text = "[ 전송실패! (빈응답) ]"
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    isProcessing = false
                    statusView.text = if (!isNetworkConnected()) "[ 연결확인! ]" else "[ 전송실패! (${e.message}) ]"
                }
            }
        }.start()
    }

    private fun uploadToWhisperApi(baseUrl: String, file: File, apiKey: String, modelName: String): String {
        val boundary = "----VoiceToTxtBoundary" + System.currentTimeMillis()
        val url = URL(baseUrl + "audio/transcriptions")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            doInput = true
            useCaches = false
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("Authorization", "Bearer " + apiKey)
            setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary)
        }

        DataOutputStream(conn.outputStream).use { out ->
            out.writeBytes("--" + boundary + "\r\n")
            out.writeBytes("Content-Disposition: form-data; name=\"model\"\r\n\r\n")
            out.writeBytes(modelName + "\r\n")

            out.writeBytes("--" + boundary + "\r\n")
            out.writeBytes("Content-Disposition: form-data; name=\"language\"\r\n\r\n")
            out.writeBytes("ko\r\n")

            out.writeBytes("--" + boundary + "\r\n")
            out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"voice.wav\"\r\n")
            out.writeBytes("Content-Type: audio/wav\r\n\r\n")

            FileInputStream(file).use { fis ->
                val buf = ByteArray(4096)
                var len: Int
                while (fis.read(buf).also { len = it } != -1) {
                    out.write(buf, 0, len)
                }
            }
            out.writeBytes("\r\n--" + boundary + "--\r\n")
            out.flush()
        }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val response = BufferedReader(InputStreamReader(stream, "UTF-8")).use { it.readText() }
        if (code !in 200..299) {
            throw RuntimeException("HTTP " + code)
        }
        return JSONObject(response).optString("text", "").trim()
    }

    private fun handleManualClose() {
        if (isProcessing) return
        if (receivedText.isNotEmpty()) {
            val edited = if (resultEdit.visibility == View.VISIBLE) resultEdit.text.toString().trim() else receivedText
            saveTextAndExit(edited.ifEmpty { receivedText })
        } else {
            processAudio(autoClose = true)
        }
    }

    private fun saveTextAndExit(text: String) {
        try {
            val firstSentence = text.split(".", "!", "?", "\n").firstOrNull { it.trim().isNotEmpty() } ?: text
            val cleanChars = firstSentence.filter { it.isLetterOrDigit() }
            val keyword = cleanChars.take(10).ifEmpty { "메모" }
            val dateStr = SimpleDateFormat("yyMMdd", Locale.getDefault()).format(Date())
            val fileName = "stt" + dateStr + "_" + keyword + ".txt"
            val dir = File(Environment.getExternalStorageDirectory(), "VoiceMemo")
            if (!dir.exists()) dir.mkdirs()
            File(dir, fileName).appendText(text + "\n")
            audioFile?.delete()
            Toast.makeText(this, "저장됨: " + fileName, Toast.LENGTH_SHORT).show()
            finish()
        } catch (_: Exception) {
            statusView.text = "[ 기타오류! ]"
        }
    }

    override fun onBackPressed() {
        handleManualClose()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        wavRecorder?.stop()
        super.onDestroy()
    }
}


    
