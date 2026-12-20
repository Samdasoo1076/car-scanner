package com.leejimin.carscanner.core

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

enum class TransportKind(val label: String) {
    CLASSIC("블루투스 (Classic SPP)"),
    BLE("블루투스 LE (UART)"),
    WIFI("Wi-Fi (TCP)"),
    DEMO("데모 모드")
}

/**
 * Byte pipe to an ELM327 adapter. The session only ever writes a command and reads whatever came
 * back inside a timeout, which is all the clones need.
 */
interface ObdTransport {
    val displayName: String
    val kind: TransportKind
    val isConnected: Boolean
    fun connect()
    fun disconnect()
    fun write(bytes: ByteArray)
    /** Bytes received within [timeoutMs]; an empty array when nothing arrived. */
    fun read(timeoutMs: Long): ByteArray
    fun flush()
}

/**
 * Classic Bluetooth SPP — the cheap mini ELM327 everyone buys.
 *
 * Some clones advertise no SPP service record, so the documented `createRfcommSocketToServiceRecord`
 * attempt falls back to the hidden channel-1 constructor through reflection before giving up.
 */
@SuppressLint("MissingPermission")
class BluetoothClassicTransport(
    private val context: Context,
    private val address: String,
    private val deviceName: String
) : ObdTransport {

    override val displayName: String = deviceName.ifBlank { address }
    override val kind = TransportKind.CLASSIC
    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override val isConnected: Boolean get() = socket?.isConnected == true

    override fun connect() {
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: throw IOException("블루투스를 지원하지 않는 기기입니다")
        if (!adapter.isEnabled) throw IOException("블루투스가 꺼져 있습니다. 설정에서 켜 주세요")
        // Discovery kills connection attempts on a Classic link, so cancel it first.
        try { adapter.cancelDiscovery() } catch (_: Exception) {}
        val device: BluetoothDevice = adapter.getRemoteDevice(address)
        // 소켓 생성과 connect()를 한 번의 시도로 묶는다. connect()에서 실패해도 소켓을 닫고
        // 350ms 뒤 리플렉션 채널 1 소켓으로 폴백한다(SppConnect).
        val connected = try {
            SppConnect.connectWithFallback(
                openStandard = { device.createRfcommSocketToServiceRecord(SPP_UUID) },
                openChannel1 = { createChannel1Socket(device) },
                connect = { it.connect() },
                close = { it.close() }
            )
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("연결이 취소되었습니다")
        }
        socket = connected
        input = connected.inputStream
        output = connected.outputStream
    }

    /** Fallback used by the SPP clones with a broken service record. */
    private fun createChannel1Socket(device: BluetoothDevice): BluetoothSocket {
        val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
        return method.invoke(device, 1) as BluetoothSocket
    }

    override fun disconnect() {
        try { input?.close() } catch (_: Exception) {}
        try { output?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        input = null
        output = null
    }

    override fun write(bytes: ByteArray) {
        val stream = output ?: throw IOException("어댑터에 연결되어 있지 않습니다")
        stream.write(bytes)
        stream.flush()
    }

    /**
     * BluetoothSocket has no public SO_TIMEOUT, so a blocking read could never be interrupted.
     * Polling available() keeps the session responsive and lets a timeout actually time out.
     */
    override fun read(timeoutMs: Long): ByteArray {
        val stream = input ?: return ByteArray(0)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val available = try {
                stream.available()
            } catch (e: IOException) {
                if (!isConnected) throw e else 0
            }
            if (available > 0) {
                val buffer = ByteArray(minOf(available, 512))
                val count = try { stream.read(buffer) } catch (e: IOException) { if (!isConnected) throw e else 0 }
                return if (count <= 0) ByteArray(0) else buffer.copyOf(count)
            }
            try { Thread.sleep(5) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return ByteArray(0) }
        }
        return ByteArray(0)
    }

    override fun flush() {
        try {
            while ((input?.available() ?: 0) > 0) input?.read(ByteArray(256))
        } catch (_: Exception) {}
    }

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}

/**
 * BLE adapters expose a transparent UART: FFF0/FFF1/FFF2, FFE0/FFE1 or the Nordic NUS.
 */
@SuppressLint("MissingPermission")
class BluetoothLeTransport(
    private val context: Context,
    private val address: String,
    private val deviceName: String
) : ObdTransport {

    override val displayName: String = deviceName.ifBlank { address }
    override val kind = TransportKind.BLE

    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private val incoming = LinkedBlockingQueue<ByteArray>()
    private val ready = CountDownLatch(1)
    @Volatile private var connected = false
    @Volatile private var failure: String? = null

    override val isConnected: Boolean get() = connected

    override fun connect() {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = manager?.adapter ?: throw IOException("블루투스를 지원하지 않는 기기입니다")
        if (!adapter.isEnabled) throw IOException("블루투스가 꺼져 있습니다. 설정에서 켜 주세요")
        val device = adapter.getRemoteDevice(address)
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("BLE 연결을 시작할 수 없습니다")
        if (!ready.await(12, TimeUnit.SECONDS)) {
            disconnect()
            throw IOException(failure ?: "BLE 서비스 검색 시간 초과")
        }
        if (!connected) {
            disconnect()
            throw IOException(failure ?: "BLE UART 특성을 찾지 못했습니다")
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                g.discoverServices()
            } else {
                connected = false
                failure = "BLE 연결이 끊어졌습니다 (status $status)"
                ready.countDown()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failure = "BLE 서비스 검색 실패 (status $status)"
                ready.countDown()
                return
            }
            var notify: BluetoothGattCharacteristic? = null
            var write: BluetoothGattCharacteristic? = null
            for (service in g.services) {
                for (characteristic in service.characteristics) {
                    val props = characteristic.properties
                    val canWrite = props and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                        BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                    val canNotify = props and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                        BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                    if (canWrite && write == null) write = characteristic
                    if (canNotify && notify == null) notify = characteristic
                }
            }
            if (write == null || notify == null) {
                failure = "BLE UART 특성을 찾지 못했습니다"
                ready.countDown()
                return
            }
            writeCharacteristic = write
            g.setCharacteristicNotification(notify, true)
            val descriptor = notify.getDescriptor(CCCD_UUID)
            if (descriptor != null) {
                if (Build.VERSION.SDK_INT >= 33) {
                    g.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(descriptor)
                }
            }
            connected = true
            ready.countDown()
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            incoming.offer(value)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val value = characteristic.value ?: return
            incoming.offer(value)
        }
    }

    override fun disconnect() {
        connected = false
        try { gatt?.disconnect() } catch (_: Exception) {}
        try { gatt?.close() } catch (_: Exception) {}
        gatt = null
        writeCharacteristic = null
        incoming.clear()
    }

    override fun write(bytes: ByteArray) {
        val g = gatt ?: throw IOException("BLE 어댑터에 연결되어 있지 않습니다")
        val characteristic = writeCharacteristic ?: throw IOException("BLE 쓰기 특성이 없습니다")
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(characteristic, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        } else {
            @Suppress("DEPRECATION")
            characteristic.value = bytes
            @Suppress("DEPRECATION")
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            g.writeCharacteristic(characteristic)
        }
    }

    override fun read(timeoutMs: Long): ByteArray {
        val first = incoming.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: return ByteArray(0)
        val out = ByteArrayOutputStream()
        out.write(first)
        // Drain anything else that arrived with it.
        while (true) {
            val more = incoming.poll(10, TimeUnit.MILLISECONDS) ?: break
            out.write(more)
        }
        return out.toByteArray()
    }

    override fun flush() {
        incoming.clear()
    }

    companion object {
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}

/** Wi-Fi ELM327 adapters listen on TCP 35000 by default. */
class WifiTcpTransport(
    private val host: String,
    private val port: Int
) : ObdTransport {

    override val displayName: String = "$host:$port"
    override val kind = TransportKind.WIFI
    private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override val isConnected: Boolean get() = socket?.isConnected == true

    override fun connect() {
        val created = Socket()
        created.connect(InetSocketAddress(host, port), 6000)
        created.soTimeout = 500
        socket = created
        input = created.getInputStream()
        output = created.getOutputStream()
    }

    override fun disconnect() {
        try { input?.close() } catch (_: Exception) {}
        try { output?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        input = null
        output = null
    }

    override fun write(bytes: ByteArray) {
        val stream = output ?: throw IOException("Wi-Fi 어댑터에 연결되어 있지 않습니다")
        stream.write(bytes)
        stream.flush()
    }

    override fun read(timeoutMs: Long): ByteArray {
        val stream = input ?: return ByteArray(0)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val available = try { stream.available() } catch (_: IOException) { 0 }
            if (available > 0) {
                val buffer = ByteArray(minOf(available, 512))
                val count = try { stream.read(buffer) } catch (_: IOException) { 0 }
                return if (count <= 0) ByteArray(0) else buffer.copyOf(count)
            }
            try { Thread.sleep(5) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return ByteArray(0) }
        }
        return ByteArray(0)
    }

    override fun flush() {
        try {
            while ((input?.available() ?: 0) > 0) input?.read(ByteArray(256))
        } catch (_: Exception) {}
    }
}

/**
 * A full simulated ELM327 + 2016 Kia Morning. Everything the app offers (gauges, DTCs, freeze frame,
 * emissions readiness, acceleration runs, trip stats) can be exercised with no car and no adapter.
 */
class DemoTransport(private val seed: Long = 20160601L) : ObdTransport {

    override val displayName: String = "데모 차량 · 기아 더 뉴 모닝 1.0"
    override val kind = TransportKind.DEMO
    private val vehicle = DemoVehicle(seed)
    private var pending: String? = null
    @Volatile private var open = false

    override val isConnected: Boolean get() = open

    override fun connect() {
        open = true
        vehicle.reset()
    }

    override fun disconnect() {
        open = false
        pending = null
    }

    override fun write(bytes: ByteArray) {
        if (!open) throw IOException("데모 모드가 꺼져 있습니다")
        pending = String(bytes, Charsets.US_ASCII).trim().uppercase()
    }

    override fun read(timeoutMs: Long): ByteArray {
        val command = pending ?: return ByteArray(0)
        pending = null
        val delay = if (command == "ATZ") 260L else 18L
        if (delay > 0) {
            try { Thread.sleep(minOf(delay, timeoutMs.coerceAtLeast(1))) } catch (_: InterruptedException) {}
        }
        val response = vehicle.respond(command)
        return (response + "\r\r>").toByteArray(Charsets.US_ASCII)
    }

    override fun flush() {
        pending = null
    }
}
