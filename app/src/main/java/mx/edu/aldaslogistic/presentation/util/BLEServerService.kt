package mx.edu.aldaslogistic.presentation.util

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.BluetoothGattCharacteristic.*
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.ParcelUuid
import android.util.Log
import androidx.annotation.RequiresPermission
import java.util.*

class BLEServerService(private val context: Context) {

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("0000aaaa-0000-1000-8000-00805f9b34fb")
        val HEART_RATE_UUID: UUID = UUID.fromString("0000aa01-0000-1000-8000-00805f9b34fb")
        val STRESS_UUID: UUID = UUID.fromString("0000aa02-0000-1000-8000-00805f9b34fb")
        val AUDIO_UUID: UUID = UUID.fromString("0000aa03-0000-1000-8000-00805f9b34fb")
        val AUDIO_END_UUID: UUID = UUID.fromString("0000aa04-0000-1000-8000-00805f9b34fb")
        val COMPASS_UUID: UUID = UUID.fromString("0000aa05-0000-1000-8000-00805f9b34fb")
        val LOCATION_UUID: UUID = UUID.fromString("0000aa06-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val bluetoothAdapter = bluetoothManager.adapter
    private var gattServer: BluetoothGattServer? = null
    private val subscribers = mutableSetOf<BluetoothDevice>()

    @SuppressLint("MissingPermission")
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    fun startServer() {
        gattServer = bluetoothManager.openGattServer(context, gattServerCallback)

        val service = BluetoothGattService(SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)

        listOf(
            HEART_RATE_UUID,
            STRESS_UUID,
            AUDIO_UUID,
            AUDIO_END_UUID,
            COMPASS_UUID,
            LOCATION_UUID
        ).forEach { uuid ->
            service.addCharacteristic(createNotifiableCharacteristic(uuid))
        }

        gattServer?.addService(service)

    }

    private fun createNotifiableCharacteristic(uuid: UUID): BluetoothGattCharacteristic {
        val characteristic = BluetoothGattCharacteristic(
            uuid,
            PROPERTY_NOTIFY,
            PERMISSION_READ
        )

        val descriptor = BluetoothGattDescriptor(
            CCCD_UUID,
            BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
        )
        descriptor.value = BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
        characteristic.addDescriptor(descriptor)

        return characteristic
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    fun stopServer() {
        gattServer?.close()
        gattServer = null
    }

    @SuppressLint("MissingPermission")
    fun notifyCharacteristic(uuid: UUID, value: ByteArray?) {
        if (value == null || value.isEmpty()) {
            Log.e("BLEServer", "❌ Valor nulo o vacío para la característica $uuid")
            return
        }

        val service = gattServer?.getService(SERVICE_UUID)
        val characteristic = service?.getCharacteristic(uuid)

        if (characteristic == null) {
            Log.e("BLEServer", "❌ Característica no encontrada para UUID: $uuid")
            return
        }

        characteristic.value = value

        subscribers.forEach { device ->
            val success = gattServer?.notifyCharacteristicChanged(device, characteristic, false)
            Log.d("BLEServer", "✅ Notificando $uuid a ${device.name ?: device.address} → $success")
        }
    }

    fun isDeviceConnected(): Boolean = subscribers.isNotEmpty()

    private val gattServerCallback = object : BluetoothGattServerCallback() {

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                subscribers.add(device)
                Log.d("BLEServer", "🔗 Dispositivo conectado: ${device.address}")
            } else {
                subscribers.remove(device)
                Log.d("BLEServer", "❌ Dispositivo desconectado: ${device.address}")
            }
        }
        @RequiresPermission(Manifest.permission.BLUETOOTH_ADVERTISE)
        override fun onServiceAdded (status: Int, service: BluetoothGattService?){
            if(status == BluetoothGatt.GATT_SUCCESS){
                Log.d("BLEServer","Servicio BLE agregado correctamente: ${service?.uuid}")
                startAdvertising()
            }else{
                Log.e("BLEServer","Fallo al agregar el servicio BLE: Status: $status")
            }
        }

        @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
        override fun onDescriptorWriteRequest(
            device: BluetoothDevice?,
            requestId: Int,
            descriptor: BluetoothGattDescriptor?,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (descriptor?.uuid == CCCD_UUID) {
                descriptor.value = value
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
                Log.d("BLEServer", "✅ Descriptor CCCD escrito correctamente: ${value?.contentToString()}")
            } else {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, null)
                Log.e("BLEServer", "❌ Escritura de descriptor desconocido")
            }
        }
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_ADVERTISE)
    private fun startAdvertising() {
        val advertiser = bluetoothAdapter.bluetoothLeAdvertiser
        if (advertiser == null) {
            Log.e("BLEServer", "❌ No se pudo obtener BLE Advertiser")
            return
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setConnectable(true)
            .setTimeout(0)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .build()

        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(ParcelUuid(SERVICE_UUID))
            .build()

        advertiser.startAdvertising(settings, data, object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
                Log.d("BLEServer", "📢 Publicidad BLE iniciada con éxito")
            }

            override fun onStartFailure(errorCode: Int) {
                Log.e("BLEServer", "❌ Error al iniciar publicidad BLE: $errorCode")
            }
        })
    }
}
