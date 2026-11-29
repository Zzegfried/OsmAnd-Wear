package net.osmand.plus.plugins.wear.protocol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID

/**
 * A bounded v1 extension for phone-owned widgets, shown read-only on the watch. It never enters
 * the basemap cache.
 */
object WidgetProtocol {
    const val SNAPSHOT_PATH = "/map/v1/widgets"
    const val PROFILE_PATH = "/map/v1/route/profile"
    const val MAX_BYTES = 8_192
    const val OK = 0
    const val DENIED = 1
    const val UNAVAILABLE = 2
    const val INVALID = 3
    const val STALE = 4
    const val PHONE_REQUIRED = 5
    const val CURRENT_TIME = 1
    const val ALTITUDE = 2
    const val RECORDING_DISTANCE = 3
    const val TIME_TO_DESTINATION = 4
    const val DISTANCE_TO_DESTINATION = 5
    const val INACTIVE = 0
    const val RECORDING = 1
    const val PAUSED = 2
    const val SAVING = 3
    private const val REQUEST_MAGIC = 0x4f575731
    private const val SNAPSHOT_MAGIC = 0x4f575831
    private const val PROFILE_MAGIC = 0x4f575031

    data class Request(val id: UUID, val session: UUID)

    /** Metres along the route and altitude; no geographic coordinates. */
    data class Profile(val totalMeters: Int, val positionMeters: Int,
        val points: List<Pair<Int, Int>>, val minLabel: String, val maxLabel: String,
        val distanceLabel: String) {
        fun valid() = totalMeters in 1..20_000_000 && positionMeters in -1..totalMeters &&
            points.size in 2..128 && points.last().first > points.first().first &&
            points.all { it.first in 0..totalMeters && it.second in -500..10_000 } &&
            points.zipWithNext().all { (a, b) -> a.first <= b.first } &&
            safe(minLabel, 24, false) && safe(maxLabel, 24, false) &&
            safe(distanceLabel, 24, false)
    }
    /**
     * The chart page's reply. With status OK, a null profile means "no route". The page settings
     * travel with it, so a watch that shows only the chart page still follows them.
     */
    data class ProfileReply(val id: UUID, val status: Int, val profile: Profile? = null,
        val motionGestures: Boolean = false, val pages: Int = WatchPages.ALL,
        val pageControls: Boolean = true) {
        fun valid() = status in OK..PHONE_REQUIRED && WatchPages.valid(pages) && (profile == null ||
            (status == OK && profile.valid()))
    }

    data class Row(val kind: Int, val title: String, val value: String, val unit: String,
        val iconKey: String, val nightMode: Boolean, val labelColor: Int, val valueColor: Int,
        val accentColor: Int = 0, val boldText: Boolean = false, val sizeMode: String = "") {
        fun valid() = kind in CURRENT_TIME..DISTANCE_TO_DESTINATION &&
            safe(title, 64, false) && safe(value, 64, true) && safe(unit, 24, true) &&
            safe(iconKey, 64, true) && safe(sizeMode, 24, true)
    }

    data class Snapshot(val id: UUID, val status: Int, val capturedUtc: Long = 0,
        val rows: List<Row> = emptyList(), val recordingState: Int = INACTIVE,
        /** The profile's watch motion-gesture setting: tilt, flick and shake on the watch. */
        val motionGestures: Boolean = false,
        /** The profile's selected watch pages, a [WatchPages] bit set. */
        val pages: Int = WatchPages.ALL,
        /** Whether the watch shows its page buttons; when false, pages change only by swiping. */
        val pageControls: Boolean = true) {
        fun valid(): Boolean {
            if (!WatchPages.valid(pages)) return false
            if (status !in OK..PHONE_REQUIRED || recordingState !in INACTIVE..SAVING) return false
            if (status != OK) return capturedUtc == 0L && rows.isEmpty()
            return capturedUtc > 0L && rows.size <= 5 && rows.all { it.valid() } &&
                rows.map { it.kind }.distinct().size == rows.size
        }
    }

    private fun safe(value: String, max: Int, empty: Boolean) = value.length <= max &&
        (empty || value.isNotEmpty()) && value.none { it.code < 0x20 || it.code == 0x7f }

    private fun DataOutputStream.id(value: UUID) { writeLong(value.mostSignificantBits); writeLong(value.leastSignificantBits) }
    private fun DataInputStream.id() = UUID(readLong(), readLong())
    private fun write(block: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().also {
        DataOutputStream(it).use(block)
    }.toByteArray().also { require(it.size <= MAX_BYTES) }
    private fun <T> read(bytes: ByteArray, block: DataInputStream.() -> T): T? = try {
        require(bytes.size in 1..MAX_BYTES)
        DataInputStream(ByteArrayInputStream(bytes)).use { input -> input.block().also { require(input.available() == 0) } }
    } catch (_: Exception) { null }

    fun encode(request: Request) = write { writeInt(REQUEST_MAGIC); id(request.id); id(request.session) }
    fun request(bytes: ByteArray): Request? = read(bytes) {
        require(readInt() == REQUEST_MAGIC); Request(id(), id())
    }

    fun encode(reply: ProfileReply): ByteArray {
        require(reply.valid())
        return write {
            writeInt(PROFILE_MAGIC); id(reply.id); writeByte(reply.status)
            writeBoolean(reply.motionGestures); writeByte(reply.pages); writeBoolean(reply.pageControls)
            writeBoolean(reply.profile != null)
            reply.profile?.let { p ->
                writeInt(p.totalMeters); writeInt(p.positionMeters); writeByte(p.points.size)
                p.points.forEach { (distance, height) -> writeInt(distance); writeInt(height) }
                writeUTF(p.minLabel); writeUTF(p.maxLabel); writeUTF(p.distanceLabel)
            }
        }
    }
    fun profileReply(bytes: ByteArray): ProfileReply? = read(bytes) {
        require(readInt() == PROFILE_MAGIC)
        val id = id(); val status = readUnsignedByte()
        val motion = readBoolean(); val pages = readUnsignedByte(); val controls = readBoolean()
        val profile = if (readBoolean()) {
            val total = readInt(); val position = readInt(); val size = readUnsignedByte()
            require(size in 2..128)
            Profile(total, position, (0 until size).map { readInt() to readInt() },
                readUTF(), readUTF(), readUTF())
        } else null
        ProfileReply(id, status, profile, motion, pages, controls).also { require(it.valid()) }
    }

    fun encode(snapshot: Snapshot): ByteArray {
        require(snapshot.valid())
        return write {
            writeInt(SNAPSHOT_MAGIC); id(snapshot.id); writeByte(snapshot.status)
            if (snapshot.status == OK) {
                writeLong(snapshot.capturedUtc); writeByte(snapshot.recordingState)
                writeByte(snapshot.rows.size)
                for (row in snapshot.rows) {
                    writeByte(row.kind); writeUTF(row.title); writeUTF(row.value); writeUTF(row.unit)
                    writeUTF(row.iconKey); writeBoolean(row.nightMode)
                    writeInt(row.labelColor); writeInt(row.valueColor); writeInt(row.accentColor)
                    writeBoolean(row.boldText); writeUTF(row.sizeMode)
                }
                writeBoolean(snapshot.motionGestures); writeByte(snapshot.pages); writeBoolean(snapshot.pageControls)
            }
        }
    }
    fun snapshot(bytes: ByteArray): Snapshot? = read(bytes) {
        require(readInt() == SNAPSHOT_MAGIC)
        val id = id(); val status = readUnsignedByte()
        val snapshot = if (status == OK) {
            val captured = readLong(); val recording = readUnsignedByte()
            val count = readUnsignedByte(); require(count <= 5)
            val rows = (0 until count).map {
                Row(readUnsignedByte(), readUTF(), readUTF(), readUTF(), readUTF(), readBoolean(),
                    readInt(), readInt(), readInt(), readBoolean(), readUTF())
            }
            Snapshot(id, status, captured, rows, recording, readBoolean(), readUnsignedByte(), readBoolean())
        } else Snapshot(id, status)
        snapshot.also { require(it.valid()) }
    }
}
