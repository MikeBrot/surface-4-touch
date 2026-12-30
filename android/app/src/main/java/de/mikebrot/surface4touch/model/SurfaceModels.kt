package de.mikebrot.surface4touch.model

data class ConnectionConfig(
    val host: String = "192.168.178.99",
    val wifiHost: String = "192.168.178.99",
    val sshPort: Int = 22,
    val monitorPort: Int = 8799,
    val user: String = "oparchy",
    val password: String = "",
    val privateKeyPem: String = "",
    val keyPassphrase: String = "",
    val sudoPassword: String = "",
    val useKeyAuth: Boolean = false,
    val connMode: String = "WLAN",
    val autoCableConnect: Boolean = true
) {
    val effectiveSudoPassword: String
        get() = sudoPassword.ifBlank { password }
}

data class MonitorStatus(
    val online: Boolean = false,
    val touchOk: Boolean = false,
    val isSurfaceKernel: Boolean = false,
    val iptsdActive: Boolean = false,
    val iptsdStatus: String = "unbekannt",
    val touchFound: Boolean = false,
    val touchDevices: List<String> = emptyList(),
    val kernel: String = "",
    val hostname: String = ""
)

data class DiagData(
    val ok: Boolean = false,
    val tempC: Int = 0,
    val turboOn: Boolean = false,
    val gov: String = "",
    val profile: String = "",
    val thermald: Boolean = false,
    val bt: Boolean = false,
    val marvellFix: Boolean = false,
    val wakeHook: Boolean = false,
    val wifiPs: Boolean = false,
    val bootDefault: Boolean = false,
    val autoCoolInstalled: Boolean = false,
    val autoGovInstalled: Boolean = false,
    val btAudioFix: Boolean = false,
    val adbBridge: Boolean = false,
    val batPct: Int = 0,
    val batStatus: String = "Unknown",
    val acOnline: Boolean = false,
    val powerW: Double = 0.0,
    val batHealth: Int = 0,
    val batCycles: Int = 0,
    val ssid: String = "",
    val btDevs: List<String> = emptyList(),
    val usbDisks: List<String> = emptyList()
)

data class TouchSettings(
    val actThresh: Int = 24,
    val deactThresh: Int = 20,
    val overshootTenths: Int = 5,
    val stabHundredths: Int = 4,
    val sizeMaxTenths: Int = 20,
    val disableOnPalm: Boolean = true,
    val disableOnStylus: Boolean = true,
    val stylusEnabled: Boolean = true,
    val touchEnabled: Boolean = true
)

data class OmarchyMenuItem(
    val id: String,
    val parent: String,
    val label: String,
    val kind: String,
    val action: String,
    val target: String
)

data class OmarchyMenuResult(
    val ok: Boolean = false,
    val parent: String = "root",
    val parentLabel: String = "Omarchy Menü",
    val up: String = "",
    val items: List<OmarchyMenuItem> = emptyList()
)

data class RemoteFileEntry(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val sizeBytes: Long = 0L,
    val sizeText: String = "",
    val modifiedEpoch: Long = 0L,
    val modifiedText: String = "",
    val permissions: String = ""
)

enum class FileClipboardMode { COPY, MOVE }

data class FileClipboard(
    val mode: FileClipboardMode,
    val items: List<RemoteFileEntry>
)

enum class FileSortMode { NAME, SIZE, DATE }

data class RemoteFilesResult(
    val ok: Boolean = false,
    val dir: String = "/home/oparchy",
    val parent: String = "/home",
    val diskUsedGb: Int = 0,
    val diskTotalGb: Int = 0,
    val diskPct: Int = 0,
    val mediaDir: String = "/run/media",
    val items: List<RemoteFileEntry> = emptyList(),
    val error: String = ""
)

data class DiscoveredHost(
    val ip: String,
    val name: String,
    val kind: String // "surface", "omarchy", "ssh"
)

data class AppUpdateInfo(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val latestVersion: String = "",
    val apkUrl: String = "",
    val releaseUrl: String = "",
    val hasUpdate: Boolean = false,
    val message: String = ""
)

data class ScreenDimensions(
    val width: Int = 1368,
    val height: Int = 912
)
