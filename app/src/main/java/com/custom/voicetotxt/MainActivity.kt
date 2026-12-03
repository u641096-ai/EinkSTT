package com.custom.voicetotxt

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Environment
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), RecognitionListener {
    private var recognizer: SpeechRecognizer? = null
    private val buffer = StringBuilder()
    private var currentPartial = ""
    private lateinit var statusView: TextView
    private lateinit var testView: TextView
    private var isTestVisible = false
    private var isDone = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(android.R.color.white)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.WHITE)
            setPadding(40, 80, 40, 40)
        }

        statusView = TextView(this).apply {
            text = "준비중"
            textSize = 26f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 40)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val testBtn = Button(this).apply {
            text = "stt test"
            textSize = 18f
            setPadding(40, 25, 40, 25)
            setOnClickListener {
                isTestVisible = !isTestVisible
                testView.visibility = if (isTestVisible) View.VISIBLE else View.GONE
                updateTestText()
            }
        }

        val closeBtn = Button(this).apply {
            text = "저장 및 창닫기"
            textSize = 18f
            setPadding(40, 25, 40, 25)
            setOnClickListener { finishAndSave() }
        }

        testView = TextView(this).apply {
            text = ""
            textSize = 18f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.START
            visibility = View.GONE
            setPadding(20, 40, 20, 20)
        }

        btnRow.addView(testBtn)
        btnRow.addView(closeBtn)
        layout.addView(statusView)
        layout.addView(btnRow)
        layout.addView(testView)
        setContentView(layout)

        val perms = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (perms.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            requestPermissions(perms, 100)
        } else {
            startListeningLoop()
        }
    }

    private fun updateTestText() {
        if (!isTestVisible) return
        val combined = (buffer.toString() + " " + currentPartial).trim()
        testView.text = if (combined.isEmpty()) "(인식 대기중)" else combined
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            startListeningLoop()
        } else {
            statusView.text = "녹음실패 (권한없음)"
            Toast.makeText(this, "마이크 및 저장소 권한이 필요합니다.", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun startListeningLoop() {
        if (isDone) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusView.text = "녹음실패 (엔진없음)"
            return
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(this@MainActivity)
            }
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        recognizer?.startListening(intent)
    }

    override fun onReadyForSpeech(params: Bundle?) {
        statusView.text = "● 녹음중"
        if (buffer.isEmpty() && currentPartial.isEmpty()) beep(ToneGenerator.TONE_PROP_BEEP, 120)
    }
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}

    override fun onError(error: Int) {
        if (isDone) return
        if (error == SpeechRecognizer.ERROR_AUDIO || error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            statusView.text = "녹음실패 ($error)"
        } else if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
            statusView.text = "오류 ($error)"
        }
        startListeningLoop()
    }

    override fun onResults(results: Bundle?) {
        val part = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
        if (!part.isNullOrEmpty()) {
            if (buffer.isNotEmpty()) buffer.append(" ")
            buffer.append(part)
        }
        currentPartial = ""
        updateTestText()
        if (!isDone) startListeningLoop()
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
        if (!partial.isNullOrEmpty()) {
            currentPartial = partial
            updateTestText()
        }
    }

    override fun onEvent(eventType: Int, params: Bundle?) {}

    override fun onBackPressed() {
        finishAndSave()
    }

    private fun finishAndSave() {
        if (isDone) return
        isDone = true
        recognizer?.destroy()
        val finalText = (buffer.toString() + " " + currentPartial).trim()
        if (finalText.isNotEmpty()) {
            try {
                val cleanChars = finalText.replace(Regex("[\\s\\\\/:*?\"<>|.]"), "")
                val keyword = cleanChars.take(6).ifEmpty { "메모" }
                val dateStr = SimpleDateFormat("yyMMdd", Locale.getDefault()).format(Date())
                val fileName = "d${dateStr}_${keyword}.txt"
                val dir = File(Environment.getExternalStorageDirectory(), "VoiceMemo")
                if (!dir.exists()) dir.mkdirs()
                File(dir, fileName).appendText(finalText + "\n")
                beep(ToneGenerator.TONE_PROP_ACK, 200)
                Toast.makeText(this, "저장됨: $fileName", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "저장 오류: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }

    private fun beep(toneType: Int, durationMs: Int) {
        try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 80).startTone(toneType, durationMs)
        } catch (_: Exception) {}
    }
}
