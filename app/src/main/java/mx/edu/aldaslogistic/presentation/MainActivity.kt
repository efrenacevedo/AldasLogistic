package mx.edu.aldaslogistic


import android.Manifest
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.RequiresPermission
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import mx.edu.aldaslogistic.presentation.theme.AldasLogisticTheme
import mx.edu.aldaslogistic.presentation.util.AudioRecorder
import mx.edu.aldaslogistic.presentation.util.BLEServerService
import java.io.File
import java.nio.ByteBuffer

class MainActivity : ComponentActivity(), SensorEventListener, LocationListener {

    private lateinit var bleServer: BLEServerService
    private lateinit var recorder: AudioRecorder
    private lateinit var sensorManager: SensorManager
    private lateinit var locationManager: LocationManager

    // Cambiar las variables normales por estados observables para Compose
    private val heartRate = mutableStateOf(0)
    private val compass = mutableStateOf("N/A")
    private val latitude = mutableStateOf(0.0)
    private val longitude = mutableStateOf(0.0)

    private var recordingStartTime: Long = 0L

    private val scope = CoroutineScope(Dispatchers.Default)

    private fun requestPermissions() {
        val permisos = arrayOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.BODY_SENSORS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            requestPermissions(permisos, 1001)
        }
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissions()

        bleServer = BLEServerService(this)
        recorder = AudioRecorder(this)
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        bleServer.startServer()
        startSensorsAndLocation()

        setContent {
            AldasLogisticTheme {
                var isRecording by remember { mutableStateOf(false) }
                var log by remember { mutableStateOf("Estado inicial") }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Usar los valores observables aquí
                    Text("❤️ Pulso: ${heartRate.value} bpm")
                    Text("🧭 Brújula: ${compass.value}")
                    Text("📍 Ubicación: ${latitude.value}, ${longitude.value}")

                    Button(onClick = {
                        scope.launch {
                            if (!isRecording) {
                                val file = recorder.startRecording()
                                recordingStartTime = System.currentTimeMillis()
                                log = "Grabando... ${file.absolutePath}"
                                isRecording = true
                            } else {
                                val elapsed = System.currentTimeMillis() - recordingStartTime
                                if (elapsed < 2000L) {
                                    log = "Grabación muy corta (${elapsed}ms)"
                                    return@launch
                                }
                                val file = recorder.stopRecording()
                                isRecording = false
                                delay(1000)
                                if (file != null && file.exists()) {
                                    log = "Enviando audio..."
                                    sendAudioInChunks(file)
                                } else {
                                    log = "Archivo inválido"
                                }
                            }
                        }
                    }) {
                        Text(if (!isRecording) "Grabar Audio" else "Detener y Enviar")
                    }

                    Text(log)
                }
            }
        }
    }

    private fun startSensorsAndLocation() {
        // Pulso
        sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)?.also {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        } ?: Log.e("SensorDebug", "❌ Sensor de frecuencia cardíaca no disponible")

        // Brújula (usa ROTATION_VECTOR para mejor compatibilidad)
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.also {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        } ?: Log.e("SensorDebug", "❌ Sensor de orientación no disponible")

        // Ubicación GPS
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5000L, 5f, this)
        } catch (e: SecurityException) {
            Log.e("MainActivity", "❌ Permiso de ubicación no concedido")
        }

        // Envío continuo por BLE cada 5 segundos
        scope.launch {
            while (true) {
                if (bleServer.isDeviceConnected()) {
                    bleServer.notifyCharacteristic(
                        BLEServerService.HEART_RATE_UUID,
                        byteArrayOf(heartRate.value.toByte())
                    )
                    bleServer.notifyCharacteristic(
                        BLEServerService.COMPASS_UUID,
                        compass.value.toByteArray()
                    )
                    sendLocation(latitude.value, longitude.value)
                    delay(5000)
                }
            }
        }
    }

    private fun sendLocation(latitude: Double, longitude: Double) {
        if (bleServer.isDeviceConnected()) {
            val buffer = ByteBuffer.allocate(16) // 8 bytes para lat + 8 bytes para long
            buffer.putDouble(latitude)
            buffer.putDouble(longitude)
            bleServer.notifyCharacteristic(
                BLEServerService.LOCATION_UUID,
                buffer.array()
            )
        }
    }
    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return
        if (event.values.isEmpty()) return

        when (event.sensor.type) {
            Sensor.TYPE_HEART_RATE -> {
                heartRate.value = event.values[0].toInt()
                Log.d("Sensor", "❤️ Frecuencia cardíaca: ${heartRate.value}")
            }

            Sensor.TYPE_ROTATION_VECTOR -> {
                val azimuth = FloatArray(3)
                val rotationMatrix = FloatArray(9)
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, azimuth)
                val degrees = Math.toDegrees(azimuth[0].toDouble()).toFloat()
                compass.value = when {
                    degrees < 0 -> "${degrees + 360}°"
                    else -> "$degrees°"
                }
                Log.d("Sensor", "🧭 Orientación: ${compass.value}")
            }
        }
    }

    override fun onLocationChanged(location: Location) {
        if (location.accuracy < 50f) { // Solo usar ubicaciones con precisión < 50 metros
            latitude.value = location.latitude
            longitude.value = location.longitude
            Log.d("MainActivity", "📍 Ubicación válida: ${latitude.value}, ${longitude.value}")

            // Enviar inmediatamente cuando recibamos una buena ubicación
            if (bleServer.isDeviceConnected()) {
                sendLocation(latitude.value, longitude.value)
            }
        } else {
            Log.d("MainActivity", "📍 Ubicación descartada por baja precisión: ${location.accuracy}m")
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun sendAudioInChunks(file: File?) {
        file ?: return
        if (!file.exists() || file.length() == 0L) return

        scope.launch {
            val bytes = file.readBytes()
            val chunkSize = 512
            val chunks = bytes.asList().chunked(chunkSize)

            for (chunk in chunks) {
                bleServer.notifyCharacteristic(BLEServerService.AUDIO_UUID, chunk.toByteArray())
                delay(200)
            }
            bleServer.notifyCharacteristic(BLEServerService.AUDIO_END_UUID, byteArrayOf(1))
        }
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    override fun onDestroy() {
        super.onDestroy()
        bleServer.stopServer()
        scope.cancel()
        sensorManager.unregisterListener(this)
    }
}
