package mx.edu.aldaslogistic.presentation.util


import android.content.Context
import kotlinx.coroutines.*
import kotlin.random.Random

class HealthSensorManager(private val context: Context) {
    private val scope = CoroutineScope(Dispatchers.Default)

    fun start(onUpdate: (Float, Int) -> Unit) {
        scope.launch {
            while (true) {
                val bpm = Random.nextFloat() * 40f + 60f  // 60-100 bpm
                val stress = Random.nextInt(0, 100)
                onUpdate(bpm, stress)
                delay(5000)
            }
        }
    }
}
