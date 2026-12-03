package com.custom.voicetotxt

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Environment
import android.speech.RecognizerIntent
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private val REQ_CODE_SPEECH = 100
    private val REQ_CODE_PERM = 200

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_CODE_PERM)
        } else {
            launchSpeechRecognizer()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CODE_PERM && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            launchSpeechRecognizer()
        } else {
            Toast.makeText(this, "저장소 권한이 필요합니다.", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun launchSpeechRecognizer() {
        beep(ToneGenerator.TONE_PROP_BEEP, 150)

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
        }
        try {
            startActivityForResult(intent, REQ_CODE_SPEECH)
        } catch (e: Exception) {
            Toast.makeText(this, "FUTO 음성인식 앱을 찾을 수 없습니다.", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CODE_SPEECH && resultCode == RESULT_OK && data != null) {
            val fullText = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            if (!fullText.isNullOrEmpty()) {
                saveToTxt(fullText)
            }
        }
        finish()
    }

    private fun saveToTxt(text: String) {
        try {
            val firstWord = text.split("\\s+".toRegex()).firstOrNull() ?: "메모"
            val keyword = firstWord.replace(Regex("[\\\\/:*?\"<>|.]"), "")
            val dateStr = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())

            val fileName = "${keyword}_${dateStr}.txt"
            val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            if (!docsDir.exists()) docsDir.mkdirs()

            File(docsDir, fileName).appendText(text + "\n")
            
            beep(ToneGenerator.TONE_PROP_ACK, 200)
            Toast.makeText(this, "저장됨: $fileName", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            beep(ToneGenerator.TONE_PROP_NACK, 300)
            Toast.makeText(this, "저장 오류: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun beep(toneType: Int, durationMs: Int) {
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            toneGen.startTone(toneType, durationMs)
        } catch (_: Exception) {}
    }
}
