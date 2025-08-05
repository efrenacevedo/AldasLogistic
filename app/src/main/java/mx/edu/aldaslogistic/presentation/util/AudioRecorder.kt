package mx.edu.aldaslogistic.presentation.util


import android.content.Context
import android.media.MediaRecorder
import android.os.Environment
import android.util.Log
import java.io.File

class AudioRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null

    fun startRecording(): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
        file = File(dir, "audio_${System.currentTimeMillis()}.3gp")

        recorder = MediaRecorder().apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.THREE_GPP)
            setOutputFile(file!!.absolutePath)
            setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB)
            prepare()
            start()
        }
        return file!!
    }

    fun stopRecording(): File? {
        recorder?.apply {
            try{
                stop()
                release()
                Log.d("AudioRecorder","Grabacion detenida correctamente")
            } catch (e: Exception){
                Log.e("AudioRecorder","Error al detener la grabacion: ${e.message}")
            }

        }
        recorder = null
        return file
    }
}



