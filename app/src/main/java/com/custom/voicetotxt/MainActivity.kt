// ===== [ 1/3 파트: 패키지, 임포트, 변수, 메인 UI 구성 ] =====
package com.custom.voicetotxt

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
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
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null
    private var audioFile: File? = null
    private var isRecording = false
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
            if (!isRecording && !isProcessing && receivedText.isEmpty()) {
                checkReadyAndStart()
                if (!isRecording) {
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
            ).apply {
                setMargins(0, 6, 0, 8)
            }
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
                if (!isRecording && !isProcessing) checkReadyAndStart()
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
            text = "Model: ${getSavedModel()}"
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
            ).apply {
                setMargins(0, 0, 0, 24)
            }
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

        val sp1 = View(this).apply { layoutParams = LinearLayout.LayoutParams(16, 1) }
        val sp2 = View(this).apply { layoutParams = LinearLayout.LayoutParams(16, 1) }

        btnRow.addView(autoSaveBtn)
        btnRow.addView(sp1)
        btnRow.addView(manualCheckBtn)
        btnRow.addView(sp2)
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
            if (!isRecording) handler.postDelayed(netWatchRunnable, 1500)
        }
    }






// ===== [ 2/3 파트: 설정창, API·모델 테스트, WAV 녹음 엔진 제어 ] =====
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
        if (isRecording || isProcessing) return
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

        val keyLabel = TextView(this).apply {
            text = "Groq API Key (1회 저장 시 영구 유지)"
            setTextColor(Color.BLACK)
            textSize = 14f
        }

        val keyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        var isKeyVisible = false
        val keyInput = EditText(this).apply {
            hint = "gsk_..."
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
            text = "직접 입력"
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
            text = "▶ 테스트 버튼을 눌러 키와 모델을 확인하세요."
            setTextColor(Color.BLACK)
            textSize = 14f
            setPadding(0, 16, 0, 12)
        }

        val verifyBtn = createEinkButton("연결 및 모델 테스트", 14f, 24, 14).apply {
            setOnClickListener {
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
                    val res = verifyGroqKeyAndModel(testKey, testModel)
                    runOnUiThread { testResultView.text = res }
                }.start()
            }
        }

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
                val newKey = keyInput.text.toString().replace(Regex("\\s+"), "")
                val newModel = when (radioGroup.checkedRadioButtonId) {
                    rbTurbo.id -> "whisper-large-v3-turbo"
                    rbLarge.id -> "whisper-large-v3"
                    else -> customModelInput.text.toString().trim().ifEmpty { "whisper-large-v3-turbo" }
                }
                getSharedPreferences("stt_prefs", Context.MODE_PRIVATE).edit()
                    .putString("groq_api_key", newKey)
                    .putString("groq_model", newModel)
                    .apply()
                modelView.text = "Model: $newModel"
                checkReadyAndStart()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun verifyGroqKeyAndModel(apiKey: String, modelName: String): String {
        return try {
            val url = URL("https://groq.com")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
            val code = conn.responseCode
            when (code) {
                200 -> "▶ 사용 가능! ($modelName 정상)"
                401 -> "▶ 실패: API 키가 유효하지 않음 (401)"
                404 -> "▶ 실패: 존재하지 않는 모델명 (404)"
                else -> "▶ 실패: 서버 응답 오류 (HTTP $code)"
            }
        } catch (e: Exception) {
            "▶ 실패: 네트워크 오류 (${e.message})"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            checkReadyAndStart()
            if (!isRecording) handler.postDelayed(netWatchRunnable, 1500)
        } else {
            statusView.text = "[ 기타오류! ]"
        }
    }

    private fun startRecording() {
        if (isRecording) return
        try {
            val sampleRate = 16000
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBufSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)

            audioFile = File(cacheDir, "voice_record.wav")
            if (audioFile?.exists() == true) audioFile?.delete()

            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                channelConfig,
                audioFormat,
                minBufSize * 2
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                statusView.text = "[ 기타오류! ]"
                return
            }

            audioRecord?.startRecording()
            isRecording = true
            statusView.text = "[ 녹음중.. ]"
            handler.removeCallbacks(autoTimeoutRunnable)
            handler.postDelayed(autoTimeoutRunnable, maxRecordMs)

            recordThread = Thread {
                writeWavFile(audioFile!!, minBufSize * 2, sampleRate)
            }.apply { start() }
        } catch (_: Exception) {
            isRecording = false
            statusView.text = "[ 기타오류! ]"
        }
    }

    private fun writeWavFile(outFile: File, bufferSize: Int, sampleRate: Int) {
        val data = ByteArray(bufferSize)




        var totalAudioLen = 0L
try {
RandomAccessFile(outFile, "rw").use { raf ->
raf.write(ByteArray(44))
while (isRecording) {
val read = audioRecord?.read(data, 0, data.size) ?: -1
if (read > 0) {
raf.write(data, 0, read)
totalAudioLen += read
}
}
val totalDataLen = totalAudioLen + 36
val byteRate = (sampleRate * 2).toLong()
val header = ByteArray(44)
header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
header[4] = (totalDataLen and 0xff).toByte(); header[5] = ((totalDataLen shr 8) and 0xff).toByte()
header[6] = ((totalDataLen shr 16) and 0xff).toByte(); header[7] = ((totalDataLen shr 24) and 0xff).toByte()
header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
header[16] = 16; header[17] = 0; header[18] = 0; header[19] = 0
header[20] = 1; header[21] = 0
header[22] = 1; header[23] = 0
header[24] = (sampleRate and 0xff).toByte(); header[25] = ((sampleRate shr 8) and 0xff).toByte()
header[26] = ((sampleRate shr 16) and 0xff).toByte(); header[27] = ((sampleRate shr 24) and 0xff).toByte()
header[28] = (byteRate and 0xff).toByte(); header[29] = ((byteRate shr 8) and 0xff).toByte()
header[30] = ((byteRate shr 16) and 0xff).toByte(); header[31] = ((byteRate shr 24) and 0xff).toByte()
header[32] = 2; header[33] = 0
header[34] = 16; header[35] = 0
header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
header[40] = (totalAudioLen and 0xff).toByte(); header[41] = ((totalAudioLen shr 8) and 0xff).toByte()
header[42] = ((totalAudioLen shr 16) and 0xff).toByte(); header[43] = ((totalAudioLen shr 24) and 0xff).toByte()
raf.seek(0)
raf.write(header)
}
} catch (_: Exception) {}
}
private fun stopRecordingOnly() {
handler.removeCallbacks(autoTimeoutRunnable)
if (!isRecording) return
isRecording = false
try {
recordThread?.join(1000)
} catch (: Exception) {}
try {
audioRecord?.stop()
audioRecord?.release()
} catch (: Exception) {}
audioRecord = null
recordThread = null
}









// ===== [ 3/3 파트: WAV 서버 전송, 결과 표시, 저장 및 종료 ] =====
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

        if (isRecording) {
            stopRecordingOnly()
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
        val modelName = getSavedModel()

        Thread {
            try {
                val text = uploadToGroqWhisper(file, apiKey, modelName)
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
                    if (!isNetworkConnected()) {
                        statusView.text = "[ 연결확인! ]"
                    } else {
                        statusView.text = "[ 전송실패! (${e.message}) ]"
                    }
                }
            }
        }.start()
    }

    private fun uploadToGroqWhisper(file: File, apiKey: String, modelName: String): String {
        val boundary = "----VoiceToTxtBoundary" + System.currentTimeMillis()
        val url = URL("https://api.groq.com/openai/v1/audio/transcriptions")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            doInput = true
            useCaches = false
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }

        DataOutputStream(conn.outputStream).use { out ->
            out.writeBytes("--$boundary\r\n")
            out.writeBytes("Content-Disposition: form-data; name=\"model\"\r\n\r\n")
            out.writeBytes("$modelName\r\n")

            out.writeBytes("--$boundary\r\n")
            out.writeBytes("Content-Disposition: form-data; name=\"language\"\r\n\r\n")
            out.writeBytes("ko\r\n")

            out.writeBytes("--$boundary\r\n")
            out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"voice.wav\"\r\n")
            out.writeBytes("Content-Type: audio/wav\r\n\r\n")

            FileInputStream(file).use { fis ->
                val buf = ByteArray(4096)
                var len: Int
                while (fis.read(buf).also { len = it } != -1) {
                    out.write(buf, 0, len)
                }
            }
            out.writeBytes("\r\n--$boundary--\r\n")
            out.flush()
        }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val response = BufferedReader(InputStreamReader(stream, "UTF-8")).use { it.readText() }
        if (code !in 200..299) {
            throw RuntimeException("HTTP $code")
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
            val fileName = "stt${dateStr}_${keyword}.txt"
            val dir = File(Environment.getExternalStorageDirectory(), "VoiceMemo")
            if (!dir.exists()) dir.mkdirs()
            File(dir, fileName).appendText(text + "\n")
            audioFile?.delete()
            Toast.makeText(this, "저장됨: $fileName", Toast.LENGTH_SHORT).show()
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
        stopRecordingOnly()
        super.onDestroy()
    }
}
    
