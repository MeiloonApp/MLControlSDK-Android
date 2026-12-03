package com.meiloon.mlcontrolcore_aos.fragment.setting

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanResult
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.jieli.jl_bt_ota.constant.StateCode
import com.jieli.jl_bt_ota.interfaces.IBluetoothCallback
import com.jieli.jl_bt_ota.interfaces.IUpgradeCallback
import com.jieli.jl_bt_ota.model.BleScanMessage
import com.jieli.jl_bt_ota.model.base.*
import com.meiloon.controlcore.global.database.entity.BluetoothEntity
import com.meiloon.controlcore.global.database.repository.DeviceRepository
import com.meiloon.mlcontrolcore_aos.adapter.BleDeviceAdapter
import com.meiloon.mlcontrolcore_aos.adapter.LogAdapter
import com.meiloon.mlcontrolcore_aos.base.BaseViewModel
import com.meiloon.mlcontrolcore_aos.data.UpdateMode
import com.meiloon.controlcore.extension.collectIn
import com.meiloon.controlcore.main.widget.ble.BleControlManager
import com.meiloon.controlcore.ota.OTAManager
import com.meiloon.controlcore.ota.ScanUiState
import com.meiloon.controlcore.ota.data.OTAProgress
import com.meiloon.controlcore.ota.util.DeviceConnectionManager
import com.meiloon.controlcore.ota.util.RetryConfig
import io.reactivex.rxjava3.core.Single
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

class OTAViewModel(private val repository: DeviceRepository) : BaseViewModel() {

    private var otaManager: OTAManager? = null
    var otaDvice: BluetoothEntity? = null
    val deviceAdapter = BleDeviceAdapter()
    val logAdapter = LogAdapter()
    private var selectedFileUri: Uri? = null
    val fileName = MutableStateFlow("尚未選擇檔案")
    val connectionStatus = MutableStateFlow("未連線")
    val otaProgress = MutableStateFlow(OTAProgress(0, 0f))
    val isOTAing = MutableStateFlow(false)
    val deviceBankMode = MutableStateFlow(UpdateMode.UNKNOW)
    val fileBankMode = MutableStateFlow(UpdateMode.UNKNOW)
    val toastEvent = MutableSharedFlow<String>()
    val isLoading = MutableStateFlow(false)
    private val connectionManager = DeviceConnectionManager(RetryConfig(2))

    // Standalone Scan properties
    val onScanDevicesChange = MutableLiveData<List<ScanResult>>(emptyList())
    private val onScanDevicesMap = mutableMapOf<String, ScanResult>()
    val uiState = MutableStateFlow<ScanUiState>(ScanUiState.Idle)

    private val otaBluetoothCallback = object : IBluetoothCallback {
        override fun onAdapterStatus(b: Boolean, b1: Boolean) {}
        override fun onDiscoveryStatus(b: Boolean, b1: Boolean) {}
        override fun onDiscovery(bluetoothDevice: BluetoothDevice, bleScanMessage: BleScanMessage) {}
        override fun onBleDataBlockChanged(bluetoothDevice: BluetoothDevice, i: Int, i1: Int) {}

        override fun onConnection(device: BluetoothDevice?, status: Int) {
            updateConnectionStatus(status, device?.address, "onConnection")
        }

        override fun onBtDeviceConnection(device: BluetoothDevice?, status: Int) {
//            updateConnectionStatus(status, device?.address, "onBtDeviceConnection")
        }

        override fun onReceiveCommand(bluetoothDevice: BluetoothDevice?, commandBase: CommandBase<out BaseParameter, out CommonResponse>?) {}
        override fun onA2dpStatus(bluetoothDevice: BluetoothDevice, i: Int) {}
        override fun onHfpStatus(bluetoothDevice: BluetoothDevice, i: Int) {}

        override fun onMandatoryUpgrade(bluetoothDevice: BluetoothDevice) {
//            addLog("提示：設備強制升級")

        }

        override fun onError(error: BaseError?) {
//            addLog("SDK 錯誤: ${error?.message}")
        }
    }

    fun toggleConnection(device: BluetoothDevice, deviceName: String) {
        val connectedAddress = connectedDevice()?.address

        if (isScanningNow()) {
            stopScanAction()
        }

        if (device.address == connectedAddress) {
            addLog("中斷與 $deviceName 的連線")
            disconnectDevice()
        } else {
            viewModelScope.launch {
                if (connectedAddress != null) {
                    addLog("更換連線，先中斷目前連線: $connectedAddress")
                    disconnectDevice()
                }

                addLog("開始連線到 $deviceName")
                connectDeviceOTA(device.address)
            }
        }
    }

    fun updateSelectedFile(context: Context, uri: Uri, name: String) {
        selectedFileUri = uri
//        addLog("已選擇檔案: $name")

        fileBankMode.value = UpdateMode.UNKNOW
        fileName.value = ""

        // 檢查是否為 UFW 檔案，如果不是則發送 Toast 事件
        if (!name.endsWith(".ufw", ignoreCase = true)) {
            viewModelScope.launch {
                toastEvent.emit("請選擇有效的 .ufw 檔案")
            }
            return
        }

        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readBytes()

                if (bytes.size < 32) return

                val off4 = bytes[4].toInt() and 0xFF
                val isDoubleBank = (off4 and 0x20) == 0

                fileName.value = name
                fileBankMode.value = if (isDoubleBank) UpdateMode.DOUBLE else UpdateMode.SINGLE
            }
        } catch (e: Exception) {
//            addLog("檔案解析失敗: ${e.message}")
            e.printStackTrace()
        }
    }

    fun updateConnectionStatus(status: Int, address: String? = null, type: String) {
        val stateText = when (status) {
            StateCode.CONNECTION_OK -> "已連線"
            StateCode.CONNECTION_CONNECTING -> "連線中"
            StateCode.CONNECTION_DISCONNECT -> "已中斷"
            StateCode.CONNECTION_FAILED -> "連接失敗"
            else -> "未知狀態($status)"
        }

        connectionStatus.value = stateText
        addLog("狀態回報: $type $stateText, mac: $address")

        if (status == StateCode.CONNECTION_OK) {
            val addr = address ?: otaManager?.connectedDevice?.address

            if (addr != null) {
                connectionManager.reset(addr)
            }

            val info = otaManager?.deviceInfo
            if (info != null) {
                deviceBankMode.value = if (info.isSupportDoubleBackup) UpdateMode.DOUBLE else UpdateMode.SINGLE
//                Log.d("獲得設備資訊", "needBootLoader: ${info.isNeedBootLoader} address: ${info.bleAddr}")
            }

            if (addr != null) {
                viewModelScope.launch {
                    val newItems = deviceAdapter.items.map {
                        it.copy(isConnected = it.device.address == addr)
                    }
                    deviceAdapter.replaceAllItems(newItems)
                }
            }
        } else if (status == StateCode.CONNECTION_DISCONNECT) {
            viewModelScope.launch {
                val newItems = deviceAdapter.items.map {
                    it.copy(isConnected = false)
                }
                deviceAdapter.replaceAllItems(newItems)
            }

            if (!isOTAing.value) {
                deviceBankMode.value = UpdateMode.UNKNOW
            }
        } else if (status == StateCode.CONNECTION_FAILED) {
            val targetAddr = address ?: otaDvice?.address ?: otaManager?.connectedDevice?.address
            if (targetAddr != null && connectionManager.incrementRetry(targetAddr)) {
                val count = connectionManager.getOrCreateState(targetAddr).count
                addLog("連線失敗，第 $count 次嘗試重新連線: $targetAddr")
                viewModelScope.launch {
                    delay(1000)
                    connectDeviceOTA(targetAddr, isRetry = true)
                }
            } else if (targetAddr != null) {
                val count = connectionManager.getOrCreateState(targetAddr).count
                addLog("連線失敗 (已達最大重連次數: $count)")
            } else {
                addLog("連線失敗 (MAC 位址無效)")
            }
        }
    }

    fun disconnectDevice() {
        val device = otaManager?.connectedDevice
        otaManager?.disconnectBluetoothDevice(device)
        otaDvice = null
    }

    fun startOTA(context: Context) {
        val uri = selectedFileUri ?: run {
//            addLog("錯誤: 尚未選擇檔案")
            return
        }

        val device = otaManager?.connectedDevice ?: run {
//            addLog("錯誤: 設備未連線")
            return
        }

        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes == null) {
//                addLog("錯誤: 無法讀取檔案內容")
                return
            }

//            addLog("準備開始 OTA (${device.address}), 檔案大小: ${bytes.size} bytes")

            otaManager?.bluetoothOption?.apply {
                firmwareFileData = bytes
            }

            otaManager?.startOTA(object : IUpgradeCallback {
                override fun onStartOTA() {
                    isOTAing.value = true
                    otaProgress.value = OTAProgress(0, 0f)
//                    addLog("OTA 已啟動")
                }

                override fun onNeedReconnect(address: String?, isPaired: Boolean) {
                    otaManager?.handleLoaderReconnect(address)
                }

                override fun onProgress(type: Int, progress: Float) {
                    val p = progress.toInt()
                    val currentProgress = otaProgress.value.progress.toInt()

                    val name = if (type == 0) "正在下載引導程序: " else "OTA升級: "
                    // 進度有更新才顯示Log
                    if (p > currentProgress) {
//                        addLog("${name} 進度: $p%")
                    }

                    otaProgress.value = OTAProgress(type, progress)
                }

                override fun onStopOTA() {
                    isOTAing.value = false
                    otaProgress.value = OTAProgress(1, 100f)
//                    addLog("OTA 成功完成")
                }

                override fun onCancelOTA() {
                    isOTAing.value = false
//                    addLog("OTA 已取消")
                }

                override fun onError(error: BaseError?) {
                    isOTAing.value = false
                    val msg = "OTA 發生錯誤: ${error?.message ?: "未知錯誤"}"
                    viewModelScope.launch {
                        toastEvent.emit(msg)
                    }
//                    addLog(msg)
                }
            })

        } catch (e: Exception) {
//            addLog("啟動 OTA 失敗: ${e.message}")
            e.printStackTrace()
        }
    }

    fun initOTAManager(context: Context) {
        if (otaManager != null) return

        val manager = OTAManager(context)
        otaManager = manager

        manager.errorReport.collectIn(viewModelScope) {
            toastEvent.emit(it)
        }

        manager.scanUiState.collectIn(viewModelScope) {
            uiState.value = it
        }

        manager.isBusy.collectIn(viewModelScope) { busy ->
            isLoading.value = busy
        }

        manager.unregisterBluetoothCallback(otaBluetoothCallback)
        manager.registerBluetoothCallback(otaBluetoothCallback)
    }

    fun checkCanUpdate(): Boolean {
        if (deviceBankMode.value == UpdateMode.UNKNOW || fileBankMode.value == UpdateMode.UNKNOW) {
            return false
        } else {
            return true
        }
    }

    fun getDevice(address: String): Single<BluetoothEntity> {
        return repository.getDevice(address)
    }

    fun isScanningNow(): Boolean = otaManager?.isScanningNow() ?: false

    fun startScanLoop(onResult: (ScanResult) -> Unit) {
        onScanDevicesMap.clear()
        onScanDevicesChange.postValue(emptyList())
        otaManager?.startScan(onResult) {
            addLog("已達到 15 秒獨立掃描時限，自動停止")
        }
    }
    fun connectDeviceOTA(address: String, isRetry: Boolean = false) {
        if (!isRetry) {
            connectionManager.reset(address)
        }
        // 若已有目標設備，則僅在 MAC 位址相符時連線；若尚無目標設備，則允許連線並建立目標
        if (otaDvice?.address == null || otaDvice?.address == address) {
            subscribeSingle<BluetoothEntity>(getDevice(address), { device ->
                otaDvice = device
                otaManager?.setTargetEntity(device)
                otaManager?.connectBluetoothDevice(device.bluetoothDevice)
            }, { error ->
                Log.w("connectDeviceOTA", "Device not in DB yet: ${error.localizedMessage}")
                val bluetoothDevice = BluetoothAdapter.getDefaultAdapter().getRemoteDevice(address)
                otaManager?.connectBluetoothDevice(bluetoothDevice)
            })
        }
    }

    fun connectedDevice(): BluetoothDevice? {
        return otaManager?.connectedDevice
    }

    fun updateScanDevices(macAddress: String, scanResult: ScanResult) {
        onScanDevicesMap[macAddress] = scanResult
        onScanDevicesChange.postValue(onScanDevicesMap.values.toList())
    }

    fun connectDeviceBLE(address: String = "") {
        otaDvice?.let { device ->
            if (address != "" && address != device.address) {
                subscribeSingle<BluetoothEntity>(getDevice(address), { device ->
                    BleControlManager.getInstance().connect(device, false)
                }, { error ->
                    Log.w("connectDeviceBLE", "error: ${error.localizedMessage}")
                })
            } else {
                BleControlManager.getInstance().connect(device, false)
            }
        }
    }

    fun stopScanAction() {
        otaManager?.stopScan()
    }

    fun cancelOTA() {
        otaManager?.cancelOTA()
    }

    override fun onCleared() {
        super.onCleared()
        stopScanAction()
        disconnectDevice()
        otaManager?.unregisterBluetoothCallback(otaBluetoothCallback)
        otaManager?.release()
    }
}
