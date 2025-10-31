package com.example.bleterminal

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.bleterminal.databinding.ActivityMainBinding
import java.util.*

@SuppressLint("MissingPermission") // Suppressed for the class, as runtime permissions are handled correctly.
class MainActivity : AppCompatActivity() {

    // Bluetooth Core Components
    private val bluetoothAdapter: BluetoothAdapter by lazy {
        val bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothManager.adapter
    }
    private val bluetoothLeScanner by lazy { bluetoothAdapter.bluetoothLeScanner }
    private var bluetoothGatt: BluetoothGatt? = null

    // State
    private var isScanning = false
    private val handler = Handler(Looper.getMainLooper())
    private val devices = mutableListOf<BluetoothDevice>()

    // UUIDs and Characteristics for Nordic UART Service
    private val UART_SERVICE_UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
    private val TX_CHARACTERISTIC_UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
    private val RX_CHARACTERISTIC_UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
    private val CCCD_DESCRIPTOR_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private var txCharacteristic: BluetoothGattCharacteristic? = null
    private var rxCharacteristic: BluetoothGattCharacteristic? = null

    // UI and Adapter
    private lateinit var deviceAdapter: DeviceAdapter
    private lateinit var binding: ActivityMainBinding

    companion object {
        private const val TAG = "BLETerminal"
        private const val PERMISSION_REQUEST_CODE = 1
        private const val SCAN_PERIOD: Long = 10000 // 10 seconds
    }

    private val requestEnableBluetooth = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            startScan()
        } else {
            Toast.makeText(this, "Bluetooth is required. Please enable it.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        initializeUI()
        checkPermissionsAndInitialize()
    }

    private fun initializeUI() {
        // Initialize the adapter first
        deviceAdapter = DeviceAdapter(devices) { device -> connectToDevice(device) }

        // Setup UI components using the binding object
        binding.devicesList.adapter = deviceAdapter
        binding.devicesList.layoutManager = LinearLayoutManager(this)
        binding.sendButton.setOnClickListener { sendData() }

        // Disable input until a device is connected
        binding.inputText.isEnabled = false
        binding.sendButton.isEnabled = false
    }

    private fun checkPermissionsAndInitialize() {
        val requiredPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN, Manifest.permission.ACCESS_FINE_LOCATION)
        }

        val missingPermissions = requiredPermissions.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }

        if (missingPermissions.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missingPermissions.toTypedArray(), PERMISSION_REQUEST_CODE)
        } else {
            initializeBluetooth()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                initializeBluetooth()
            } else {
                Toast.makeText(this, "Permissions were denied. The app cannot function.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun initializeBluetooth() {
        if (!bluetoothAdapter.isEnabled) {
            val enableBtIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
            requestEnableBluetooth.launch(enableBtIntent)
        } else {
            startScan()
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun startScan() {
        if (isScanning) return
        devices.clear()
        deviceAdapter.notifyDataSetChanged()

        val scanSettings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        bluetoothLeScanner.startScan(null, scanSettings, scanCallback)
        isScanning = true
        binding.receivedText.text = "Scanning for devices..."
        handler.postDelayed({ stopScan() }, SCAN_PERIOD)
    }

    private fun stopScan() {
        if (isScanning) {
            bluetoothLeScanner.stopScan(scanCallback)
            isScanning = false
            binding.receivedText.text = if (devices.isEmpty()) "Scan finished. No devices found." else "Select a device to connect."
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            if (device.name != null && devices.none { it.address == device.address }) {
                devices.add(device)
                runOnUiThread { deviceAdapter.notifyItemInserted(devices.size - 1) }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            Log.e(TAG, "Scan failed with error code: $errorCode")
            binding.receivedText.text = "Scan failed: $errorCode"
        }
    }

    private fun connectToDevice(device: BluetoothDevice) {
        stopScan()
        binding.receivedText.text = "Connecting to ${device.name ?: "Unknown Device"}..."
        bluetoothGatt = device.connectGatt(this, false, gattCallback)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            val deviceName = gatt.device.name ?: gatt.device.address
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    Log.i(TAG, "Connected to $deviceName")
                    runOnUiThread { binding.receivedText.text = "Connected! Discovering services..." }
                    bluetoothGatt?.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    Log.i(TAG, "Disconnected from $deviceName")
                    runOnUiThread {
                        binding.receivedText.text = "Disconnected"
                        binding.inputText.isEnabled = false
                        binding.sendButton.isEnabled = false
                    }
                    gatt.close()
                    bluetoothGatt = null
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.w(TAG, "onServicesDiscovered received: $status")
                return
            }
            val uartService = gatt.getService(UART_SERVICE_UUID)
            if (uartService == null) {
                Log.w(TAG, "UART Service not found!")
                runOnUiThread { binding.receivedText.text = "UART service not found on this device." }
                return
            }
            txCharacteristic = uartService.getCharacteristic(TX_CHARACTERISTIC_UUID)
            rxCharacteristic = uartService.getCharacteristic(RX_CHARACTERISTIC_UUID)
            if (txCharacteristic == null || rxCharacteristic == null) {
                Log.w(TAG, "UART TX or RX Characteristic not found!")
                runOnUiThread { binding.receivedText.text = "UART characteristics not found." }
                return
            }
            enableNotifications(gatt, rxCharacteristic!!)
        }

        private fun enableNotifications(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            gatt.setCharacteristicNotification(characteristic, true)
            val descriptor = characteristic.getDescriptor(CCCD_DESCRIPTOR_UUID)
            descriptor?.let {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(it, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    it.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    gatt.writeDescriptor(it)
                }
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt?, descriptor: BluetoothGattDescriptor?, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                runOnUiThread {
                    binding.receivedText.text = "Ready to send/receive data!"
                    binding.inputText.isEnabled = true
                    binding.sendButton.isEnabled = true
                    binding.inputText.hint = "Type message here"
                }
            }
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            val data = characteristic.value
            val receivedMessage = String(data, Charsets.UTF_8)
            Log.i(TAG, "Received: $receivedMessage")
            runOnUiThread {
                binding.receivedText.append("\nReceived: $receivedMessage")
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                Log.i(TAG, "Wrote: ${String(characteristic.value, Charsets.UTF_8)}")
            } else {
                Log.e(TAG, "Failed to write characteristic. Status: $status")
            }
        }
    }

    private fun sendData() {
        val message = binding.inputText.text.toString()
        if (message.isEmpty() || txCharacteristic == null || bluetoothGatt == null) {
            Toast.makeText(this, "Not connected or message is empty", Toast.LENGTH_SHORT).show()
            return
        }
        val data = message.toByteArray(Charsets.UTF_8)
        txCharacteristic?.value = data
        bluetoothGatt?.writeCharacteristic(txCharacteristic)
        binding.inputText.text.clear()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopScan()
        bluetoothGatt?.close()
        bluetoothGatt = null
        handler.removeCallbacksAndMessages(null)
    }
}
