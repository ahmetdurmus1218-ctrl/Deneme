package io.github.ahmetdurmus1218.jarvis.gate

/**
 * Messenger protocol between Kale (this app) and Kapı (the gate APK).
 * Keep in sync with androidApp/src/main/kotlin/.../GateProtocol.kt.
 */
object GateProtocol {
    const val KALE_PACKAGE = "io.github.ahmetdurmus1218.jarvis"
    const val GATE_PACKAGE = "io.github.ahmetdurmus1218.jarvis.gate"
    const val GATE_SERVICE = "io.github.ahmetdurmus1218.jarvis.gate.GateService"

    const val MSG_PING = 1
    const val MSG_PONG = 2
    const val MSG_DOWNLOAD = 3
    const val MSG_PROGRESS = 4
    const val MSG_DONE = 5
    const val MSG_ERROR = 6
    const val MSG_CANCEL = 7
    /** One approved Wikipedia search (since 1.1): KEY_URL in, MSG_QUERY_DONE with KEY_TEXT out. */
    const val MSG_QUERY = 8
    const val MSG_QUERY_DONE = 9
    /**
     * Since 1.18: the piece record of a running download (KEY_PIECES; absent = cleared), so Rick
     * keeps it next to the partial file and hands it back (KEY_PIECES in MSG_DOWNLOAD) next time.
     */
    const val MSG_PIECES = 10
    /**
     * Since 1.25 (D135): the phone ↔ PC link over a hotspot or Wi-Fi. MSG_LAN_FIND → MSG_LAN_FOUND with
     * KEY_HOSTS (PCs that answered on this phone's local networks); MSG_LAN_OPEN with KEY_HOST →
     * MSG_LAN_OPENED with KEY_FD: one end of a local socket pair the gate pumps to and from the PC. Only
     * private addresses on the phone's own networks, only the link's port. Without the local network
     * permission: MSG_ERROR with KEY_CODE = CODE_LAN_PERMISSION. MSG_PONG carries KEY_LAN (gate can) and
     * KEY_LAN_PERMITTED.
     */
    const val MSG_LAN_FIND = 11
    const val MSG_LAN_FOUND = 12
    const val MSG_LAN_OPEN = 13
    const val MSG_LAN_OPENED = 14

    /**
     * A model that is a folder of many files (D169, Qwen4 35B on the chip). MSG_BUNDLE is one approved download, checked against
     * the gate's own lock like every other; KEY_PIECES says which pieces Rick already has. The gate asks for a file when it
     * needs it (MSG_BUNDLE_FILE with KEY_INDEX) and gets it as MSG_BUNDLE_FD; it tells every piece that is on disk and whose
     * SHA-256 was right (MSG_BUNDLE_PIECE), so Rick can keep the record next to its files. MSG_PONG carries KEY_BUNDLES.
     */
    const val MSG_BUNDLE = 15
    const val MSG_BUNDLE_FILE = 16
    const val MSG_BUNDLE_FD = 17
    const val MSG_BUNDLE_PIECE = 18

    const val KEY_ITEM_ID = "itemId"
    const val KEY_URL = "url"
    const val KEY_SHA256 = "sha256"
    const val KEY_SIZE = "size"
    const val KEY_FILE_NAME = "fileName"
    /** Writable ParcelFileDescriptor of the destination file in Kale's private storage. */
    const val KEY_FD = "fd"
    const val KEY_OFFSET = "offset"
    const val KEY_BYTES = "bytes"
    const val KEY_TOTAL = "total"
    const val KEY_HOST = "host"
    const val KEY_MESSAGE = "message"
    const val KEY_VERSION = "version"
    const val KEY_TEXT = "text"
    const val KEY_PIECES = "pieces"
    const val KEY_HOSTS = "hosts"
    const val KEY_CODE = "code"
    const val KEY_LAN = "lan"
    const val KEY_BUNDLES = "bundles"
    const val KEY_INDEX = "index"
    const val KEY_LAN_PERMITTED = "lanPermitted"
    const val CODE_LAN_PERMISSION = "lan-permission"
    /** StatusActivity extra: ask Android for the local network permission right away. */
    const val EXTRA_ASK_LAN = "askLan"
}
