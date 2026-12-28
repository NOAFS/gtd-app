// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import gtd.core.log.Change
import gtd.core.log.ChangeLog
import gtd.core.log.Heads
import gtd.sync.SyncState.OwnFile
import kotlin.io.encoding.Base64

/** Another phone took the data to the folder whose whole path is [to]. [Sync] goes after them. */
internal class FolderMoved(val to: List<String>) : Exception("The folder has moved")

/**
 * Keeps the changes of this phone and those in the folder equal.
 *
 * Every phone writes only its own files, and files never change once written, so there is nothing
 * to lock and the server cannot create conflicting copies. Being interrupted at any point leaves
 * the folder valid: the next synchronisation starts by looking at what is really there.
 *
 * It is not safe to call it from two threads at once; [Sync] takes care of that.
 */
internal class SyncEngine(
    private val log: ChangeLog,
    private val store: StateStore,
    private val folder: RemoteFolder,
    private val crypto: Crypto,
    private val now: () -> Long,
    private val limits: Limits = Limits(),
) {
    /** Smaller in tests, so that everything happens sooner. */
    data class Limits(
        val changesPerFile: Int = 2000,
        /** Change files after which a full copy is written and the old ones are deleted. */
        val filesPerFull: Int = 30,
        val auditEvery: Long = 7 * DAY,
        val retryDamagedAfter: Long = DAY,
        /** Files of a device that has written nothing for this long are deleted once copied. */
        val retireAfter: Long = 90 * DAY,
        val abandonedUpload: Long = 7 * DAY,
    )

    private val format = FileFormat(crypto)
    private var received = 0
    private var sent = 0
    private var updateNeeded = false

    /** Files not to try again in this synchronisation. */
    private val skip = HashSet<String>()

    /** A file disappeared after listing the folder, because its device has just tidied up. */
    private var outdated = false

    // ---- Connecting -------------------------------------------------------------------------

    /** Prepares an empty folder with a new key, and uploads what the phone already has. */
    fun create(password: String): SyncResult {
        if (hasData()) {
            // If it was this same phone, cut off just after creating it, the password will fit.
            return try {
                join(password)
            } catch (e: SyncException) {
                throw if (e.problem == Problem.WrongPassword) SyncException(Problem.AlreadyCreated, e) else e
            }
        }
        val epoch = Epoch.after(epochNames().maxOrNull(), crypto.randomSuffix())
        val key = crypto.newKey()
        val keyFile = crypto.lockKey(key, password)
        folder.makeFolder(epoch)
        putKeyFile(epoch, keyFile)
        store.save(SyncState(epoch, key, Base64.encode(keyFile), isUnseen = true))
        return sync()
    }

    /**
     * Joins a folder that already has data: after reinstalling, on another phone, or when the
     * password was changed. What is on the phone is kept and merged.
     */
    fun join(password: String): SyncResult {
        val epoch = completeEpochs().keys.maxOrNull() ?: throw SyncException(Problem.NothingToJoin)
        val keyFile = folder.get("$epoch/$KEY_FILE") ?: throw SyncException(Problem.NothingToJoin)
        val key = try {
            crypto.unlockKey(keyFile, password)
        } catch (e: DamagedFileException) {
            throw SyncException(Problem.Damaged(1), e)
        } ?: throw SyncException(Problem.WrongPassword)
        val before = store.load()
        if (before?.epoch != epoch || before.key != key) {
            store.save(SyncState(epoch, key, Base64.encode(keyFile), isFresh = true, isUnseen = true))
        }
        return sync()
    }

    /** Whether this folder says where the data of this phone went. */
    fun hasNotice(epoch: String): Boolean = folder.list(epoch).orEmpty().any { it.name == MOVED_FILE }

    /** Whether the folder already has data to join. */
    fun hasData(): Boolean = completeEpochs().isNotEmpty()

    // ---- Synchronising ----------------------------------------------------------------------

    fun sync(): SyncResult {
        received = 0
        sent = 0
        updateNeeded = false
        skip.clear()
        finishPasswordChange()
        val problem = syncEpoch()
        cleanPreviousEpoch()
        return SyncResult(received, sent, problem)
    }

    private fun syncEpoch(): Problem? {
        // The database came back from a copy: what this remembers may be ahead of it.
        if (state().device != log.device) forgetFiles()
        val epoch = state().epoch
        val epochs = completeEpochs()
        if (epochs[epoch].orEmpty().any { it.name == MOVED_FILE }) movedTo()?.let { throw FolderMoved(it) }
        val newest = epochs.keys.maxOrNull()
        if (newest != null && newest > epoch) throw SyncException(Problem.PasswordChanged)
        if (newest != epoch) {
            // Of a folder deleted without waiting for everybody, only the notice is left.
            movedTo()?.let { throw FolderMoved(it) }
            if (state().isArriving || state().isUnseen && folder.list() == null) throw SyncException(Problem.Moved)
            // The folder was emptied, or went back to an old copy. This phone puts its part back.
            folder.makeFolder(epoch)
            putKeyFile(epoch, Base64.decode(state().keyFile))
        }

        var files = dataFiles(epochs[epoch] ?: folder.list(epoch).orEmpty())
        // Without memory of what it uploaded, a phone cannot tell its files from those of a clone.
        if (isDuplicated(files) || (state().isFresh && ownHead() > 0)) becomeNewDevice(files)
        update { it.copy(isFresh = false) }
        for (attempt in 1..ATTEMPTS) {
            if (attempt > 1) files = dataFiles(folder.list(epoch).orEmpty())
            outdated = false
            pull(files)
            if ((state().known[log.device] ?: 0) > state().published) {
                // Others have read more from this device than this phone has uploaded.
                becomeNewDevice(files)
                pull(files)
            }
            if (!outdated) break
        }
        push(files)
        return problemWith(files)
    }

    private fun problemWith(files: List<DataFile>): Problem? {
        val state = state()
        val heads = log.heads()
        val damaged = files.count { it.name in state.damaged && it.device != log.device && it.to > (heads[it.device] ?: 0) }
        return when {
            updateNeeded -> Problem.UpdateNeeded
            damaged > 0 -> Problem.Damaged(damaged)
            state.missing().isNotEmpty() -> Problem.MissingChanges
            else -> null
        }
    }

    private fun state() = store.load() ?: error("Not connected")

    private inline fun update(change: (SyncState) -> SyncState): SyncState = change(state()).also(store::save)

    private fun epochNames() = folder.list().orEmpty().filter { it.isFolder && Epoch.isName(it.name) }.map { it.name }

    /** The key file is the last thing written, so an epoch without it was never finished. */
    private fun completeEpochs(): Map<String, List<RemoteFile>> = epochNames()
        .associateWith { folder.list(it).orEmpty() }
        .filterValues { files -> files.any { it.name == KEY_FILE } }

    private fun putKeyFile(epoch: String, keyFile: ByteArray) {
        val path = "$epoch/$KEY_FILE"
        folder.create(path, keyFile)
        if (folder.get(path)?.contentEquals(keyFile) != true) throw SyncException(Problem.ServerAltersFiles)
    }

    /** The data files of the epoch. On the way, it deletes uploads that were cut off. */
    private fun dataFiles(all: List<RemoteFile>): List<DataFile> {
        val epoch = state().epoch
        all.filter { it.name.endsWith(UPLOADING) }.forEach { file ->
            val mine = DataFile.of(file.copy(name = file.name.removeSuffix(UPLOADING)))?.device == log.device
            if (mine || isOlderThan(file.modified, limits.abandonedUpload)) folder.delete("$epoch/${file.name}")
        }
        return all.mapNotNull(DataFile::of)
    }

    private fun isOlderThan(modified: Long?, age: Long): Boolean {
        // Both times are the server's, so the phone's clock does not matter.
        val now = folder.serverTime ?: return false
        return modified != null && now - modified > age
    }

    private fun ownHead() = log.heads()[log.device] ?: 0

    private fun SyncState.missing(): Heads {
        val heads = log.heads()
        return known.filter { (device, seq) -> device != log.device && seq > (heads[device] ?: 0) }
    }

    // ---- Reading ----------------------------------------------------------------------------

    private fun pull(files: List<DataFile>) {
        val names = files.mapTo(HashSet()) { it.name }
        update { s ->
            s.copy(
                readFulls = s.readFulls intersect names,
                damaged = s.damaged.filter { (name, at) -> name in names && now() - at in 0..limits.retryDamagedAfter },
            )
        }
        val blocked = HashSet<String>()
        while (true) {
            files.filterIsInstance<DataFile.Changes>().filter { it.device != log.device }
                .groupBy { it.device }
                .forEach { (device, own) -> if (device !in blocked) readChanges(device, own, blocked) }
            val full = nextFull(files, blocked) ?: break
            readFull(full, blocked)
        }
    }

    private fun readChanges(device: String, files: List<DataFile.Changes>, blocked: MutableSet<String>) {
        while (true) {
            val head = log.heads()[device] ?: 0
            val damaged = state().damaged
            val file = files.filter { it.name !in damaged && it.name !in skip && head + 1 in it.from..it.to }.maxByOrNull { it.to } ?: return
            reading(file) { _, lines ->
                val changes = lines.toList()
                if (changes.map { it.device to it.seq } != (file.from..file.to).map { device to it }) {
                    throw DamagedFileException("It does not contain what its name says")
                }
                receive(changes.asSequence(), blocked)
            }
            if (device in blocked) return
        }
    }

    /**
     * The next full copy worth reading: only when something is missing that change files do not
     * bring. First those of the device it is missing from, and always the most recent.
     */
    private fun nextFull(files: List<DataFile>, blocked: Set<String>): DataFile.Full? {
        val state = state()
        val heads = log.heads()
        val fulls = files.filterIsInstance<DataFile.Full>()
            .filter { it.device != log.device && it.name !in state.readFulls && it.name !in state.damaged && it.name !in skip }
            .sortedWith(compareByDescending<DataFile.Full> { it.modified ?: 0 }.thenByDescending { it.to })
        val missing = state.missing().keys - blocked
        return fulls.firstOrNull { it.device !in blocked && (it.rescue || it.to > (heads[it.device] ?: 0)) }
            ?: fulls.firstOrNull { it.device in missing }
            ?: fulls.firstOrNull().takeIf { missing.isNotEmpty() }
    }

    private fun readFull(file: DataFile.Full, blocked: MutableSet<String>) {
        skip += file.name
        reading(file) { header, lines ->
            val reached = HashMap<String, Long>()
            receive(
                lines.onEach { line ->
                    if (line.seq != (reached[line.device] ?: 0) + 1) throw DamagedFileException("Changes are missing")
                    reached[line.device] = line.seq
                },
                blocked,
            )
            if (reached != header.heads.filterValues { it > 0 }) throw DamagedFileException("Changes are missing")
            // With something it could not understand, it will have to be read again after updating.
            if (reached.keys.none { it in blocked }) update { it.copy(readFulls = it.readFulls + file.name) }
        }
    }

    /** Downloads and opens a file. If it is damaged it is noted and the rest goes on. */
    private fun reading(file: DataFile, use: (Header, Sequence<Line>) -> Unit) {
        val state = state()
        try {
            val bytes = folder.get("${state.epoch}/${file.name}")
            if (bytes == null) {
                skip += file.name
                outdated = true
                return
            }
            val (header, lines) = format.read(state.key, state.epoch, file.name, bytes)
            use(header, lines)
            update { s -> s.copy(known = s.known.join(header.heads)) }
        } catch (_: DamagedFileException) {
            update { it.copy(damaged = it.damaged + (file.name to now())) }
        }
    }

    /**
     * Stores in batches the changes that are new. A device is blocked at the first change that
     * this version of the app does not understand, and goes on after updating.
     */
    private fun receive(lines: Sequence<Line>, blocked: MutableSet<String>) {
        val heads = log.heads()
        lines.filter { it.device != log.device && it.seq > (heads[it.device] ?: 0) }
            .filter { line ->
                if (line.change == null) {
                    blocked += line.device
                    updateNeeded = true
                }
                line.device !in blocked
            }
            .mapNotNull { it.change }
            .chunked(BATCH)
            .forEach {
                log.receive(it)
                received += it.size
            }
    }

    // ---- Writing ----------------------------------------------------------------------------

    private fun push(files: List<DataFile>) {
        val lost = reviewOwnFiles(files)
        val fulls = ownFulls()
        var reached = fulls.maxOfOrNull { it.to } ?: 0
        val changes = ownChanges()
        while (true) reached = changes.filter { reached + 1 in it.from..it.to }.maxOfOrNull { it.to } ?: break

        val head = ownHead()
        if (reached > 0 || fulls.isNotEmpty()) {
            while (reached < head) reached = uploadChanges(reached)
        }
        val heads = log.heads().filterValues { it > 0 }
        if (heads.isEmpty()) return
        val lastFull = fulls.maxOfOrNull { it.to }
        val lonely = heads.filterKeys { it != log.device } - announced(heads, files)
        val copied = ownFulls().mapNotNull { state().own.getValue(it.name).heads }
        val unsaved = lonely.any { (device, seq) -> copied.none { (it[device] ?: 0) >= seq } }
        if (lost || lastFull == null || unsaved || ownFiles().any { state().isStale(it) } || ownChanges().count { it.from > lastFull } >= limits.filesPerFull) {
            // A phone with no changes of its own does not draw attention to its full copies.
            uploadFull(rescue = unsaved || (lonely.isNotEmpty() && head == 0L))
        }
        deleteCovered()
        retireOldDevices(files)
    }

    /**
     * The devices whose own files are all in the folder. The others are known to this phone but
     * lost there, or came from a copy in a file.
     */
    private fun announced(heads: Heads, files: List<DataFile>): Set<String> {
        val damaged = state().damaged
        val there = HashMap<String, Long>()
        files.filter { it.name !in damaged }.forEach { there[it.device] = maxOf(there[it.device] ?: 0, it.to) }
        return heads.filter { (device, seq) -> seq <= (there[device] ?: 0) }.keys
    }

    /** Compares what this phone uploaded with what is there. True if something was lost. */
    private fun reviewOwnFiles(files: List<DataFile>): Boolean {
        val sizes = files.filter { it.device == log.device }.associate { it.name to it.size }
        val state = state()
        val audit = now() - state.lastAudit !in 0..limits.auditEvery
        var lost = false
        val own = state.own.mapNotNull { (name, file) ->
            val size = sizes[name]
            when {
                size == null && file.pending ->
                    // The upload may still be on its way, so its name is remembered for a while.
                    (name to file).takeIf { now() - file.at in 0..limits.abandonedUpload }
                size == null -> null.also { lost = true }
                size != file.size || (audit && !isIntact(name, file)) -> {
                    folder.delete("${state.epoch}/$name")
                    lost = true
                    null
                }
                else -> name to file.copy(pending = false)
            }
        }.toMap()
        if (audit) repairKeyFile()
        update { it.copy(own = own, lastAudit = if (audit) now() else it.lastAudit) }
        // What is still missing after so long may have been lost with a phone. If somebody has it,
        // their next file will say so again.
        if (audit) update { s -> s.copy(known = s.known - s.missing().keys) }
        return lost
    }

    /** Without it nobody else could open anything, so it is worth checking. */
    private fun repairKeyFile() {
        val state = state()
        val path = "${state.epoch}/$KEY_FILE"
        val good = Base64.decode(state.keyFile)
        if (folder.get(path)?.contentEquals(good) == true) return
        folder.delete(path)
        putKeyFile(state.epoch, good)
    }

    private fun isIntact(name: String, file: OwnFile) =
        folder.get("${state().epoch}/$name")?.let(crypto::sha256) == file.sha256

    private fun ownFiles() = state().own.filterValues { !it.pending }.keys
        .mapNotNull { DataFile.of(RemoteFile(it, isFolder = false, size = 0, modified = null)) }

    /** It still says something that has been erased here. */
    private fun SyncState.isStale(file: DataFile) = own.getValue(file.name).erasures < log.erasures

    private fun ownFulls() = ownFiles().filterIsInstance<DataFile.Full>()
    private fun ownChanges() = ownFiles().filterIsInstance<DataFile.Changes>()

    private fun uploadChanges(after: Long): Long {
        val state = state()
        val erasures = log.erasures
        val changes = log.changes(log.device, after, limits.changesPerFile)
        val to = changes.last().seq
        val name = DataFile.changesName(log.device, after + 1, to, crypto.randomSuffix())
        val heads = log.heads() + (log.device to to)
        upload(state.epoch, name, format.write(state.key, state.epoch, name, heads, changes.asSequence()), erasures)
        sent += changes.size
        return to
    }

    private fun uploadFull(rescue: Boolean) {
        val state = state()
        val before = ownFulls().maxOfOrNull { it.to } ?: 0
        val published = maxOf(before, ownChanges().maxOfOrNull { it.to } ?: 0)
        val erasures = log.erasures
        val (name, bytes, heads) = fullCopy(state.epoch, state.key, rescue)
        upload(state.epoch, name, bytes, erasures, heads)
        // The old files are deleted because of this one, so it has to be really there.
        if (!isIntact(name, state().own.getValue(name))) {
            folder.delete("${state.epoch}/$name")
            update { it.copy(own = it.own - name) }
            throw SyncException(Problem.ServerAltersFiles)
        }
        sent += (ownHead() - published).coerceAtLeast(0).toInt()
    }

    private fun fullCopy(epoch: String, key: String, rescue: Boolean): Triple<String, ByteArray, Heads> {
        val heads = log.heads().filterValues { it > 0 }
        val name = DataFile.fullName(log.device, heads[log.device] ?: 0, rescue, crypto.randomSuffix())
        return Triple(name, format.write(key, epoch, name, heads, allChanges(heads)), heads)
    }

    /** Every change up to [heads], a few at a time. */
    private fun allChanges(heads: Heads): Sequence<Change> = sequence {
        for ((device, head) in heads.entries.sortedBy { it.key }) {
            var after = 0L
            while (after < head) {
                val some = log.changes(device, after, BATCH).filter { it.seq <= head }
                yieldAll(some)
                after = some.last().seq
            }
        }
    }

    /** The name is noted first: if it is cut off halfway, the file is recognised afterwards. */
    private fun upload(epoch: String, name: String, bytes: ByteArray, erasures: Long, heads: Heads? = null) {
        val file = OwnFile(bytes.size.toLong(), crypto.sha256(bytes), now(), heads = heads, erasures = erasures)
        update { it.copy(own = it.own + (name to file), published = maxOf(it.published, ownHead())) }
        folder.create("$epoch/$name", bytes)
        update { it.copy(own = it.own + (name to file.copy(pending = false)), isUnseen = false, isArriving = false) }
    }

    /** Keeps the last two full copies, and the changes after the older one, in case one fails. */
    private fun deleteCovered() {
        // Those that still say what was erased do not wait for a second one.
        val stale = ownFiles().filter { state().isStale(it) }
        if (stale.isNotEmpty() && ownFulls().any { !state().isStale(it) }) stale.forEach(::deleteOwn)
        val state = state()
        val fulls = ownFulls().sortedWith(
            compareByDescending<DataFile.Full> { it.to }.thenByDescending { state.own.getValue(it.name).at },
        )
        val older = fulls.getOrNull(1) ?: return
        val unneeded = fulls.drop(2) + ownChanges().filter { it.to <= older.to }
        unneeded.forEach(::deleteOwn)
    }

    private fun deleteOwn(file: DataFile) {
        folder.delete("${state().epoch}/${file.name}")
        update { it.copy(own = it.own - file.name) }
    }

    /**
     * Each reinstallation leaves behind the files of a device that no longer exists. If it does
     * come back, it will see that its files are missing and upload them again.
     */
    private fun retireOldDevices(files: List<DataFile>) {
        val state = state()
        val copied = ownFulls().mapNotNull { state.own.getValue(it.name).heads }
        files.filter { it.device != log.device }.groupBy { it.device }.forEach { (device, theirs) ->
            // After so long nobody is going to repair a damaged file, so it is no reason to wait.
            val to = theirs.filter { it.name !in state.damaged }.maxOfOrNull { it.to } ?: 0
            if (theirs.all { isOlderThan(it.modified, limits.retireAfter) } &&
                copied.any { (it[device] ?: 0) >= maxOf(to, state.known[device] ?: 0) }
            ) {
                theirs.forEach { folder.delete("${state.epoch}/${it.name}") }
            }
        }
    }

    // ---- Repeated devices -------------------------------------------------------------------

    /**
     * Whether another installation is writing as this same device. It happens when a backup of the
     * phone is restored or cloned, and both would give the same number to different changes.
     */
    private fun isDuplicated(files: List<DataFile>): Boolean {
        val own = state().own
        return files.any { it.device == log.device && it.name !in own }
    }

    /**
     * Keeps as the old device only what is certain to be equal in the folder, and the rest goes on
     * as a new device. If something could not be compared it will be there twice, under two
     * devices, which changes nothing on screen; the opposite would lose it.
     */
    private fun becomeNewDevice(files: List<DataFile>) {
        val old = log.device
        val equal = BooleanArray(ownHead().toInt() + 1)
        val different = HashSet<Long>()
        val copies = files.filterIsInstance<DataFile.Full>().filter { it.device != old }
            .groupBy { it.device }.values.map { it.maxBy(DataFile.Full::to) }
        for (file in files.filter { it.device == old } + copies) {
            reading(file) { _, lines ->
                lines.filter { it.device == old && it.seq < equal.size }.chunked(BATCH).forEach { batch ->
                    val mine = log.changes(old, batch.first().seq - 1, batch.size).associateBy { it.seq }
                    batch.forEach { if (it.change?.isSameAs(mine[it.seq]) == true) equal[it.seq.toInt()] = true else different += it.seq }
                }
            }
        }
        val keep = (1L until equal.size).takeWhile { equal[it.toInt()] && it !in different }.lastOrNull() ?: 0
        log.renewDevice(keep)
        check(log.device != old) { "The device should have changed" }
        // What came from the old device was passed over as its own, so it has to be read again.
        skip.clear()
        forgetFiles()
    }

    private fun forgetFiles() {
        update { it.copy(device = log.device, own = emptyMap(), published = 0, readFulls = emptySet()) }
    }

    // ---- Changing the password --------------------------------------------------------------

    /**
     * Changes the password and also the key, so that whoever had the old ones can no longer read
     * anything new. The other phones will ask for the new password.
     */
    fun changePassword(password: String): SyncResult {
        val before = sync()
        if (before.problem == Problem.UpdateNeeded) return before
        val old = state()
        val epoch = Epoch.after(old.epoch, crypto.randomSuffix())
        val key = crypto.newKey()
        val keyFile = crypto.lockKey(key, password)
        val erasures = log.erasures
        val (name, bytes, heads) = fullCopy(epoch, key, rescue = true)
        val own = mapOf(name to OwnFile(bytes.size.toLong(), crypto.sha256(bytes), now(), pending = false, heads = heads, erasures = erasures))
        update {
            it.copy(
                next = SyncState.Next(epoch, key, Base64.encode(keyFile), own),
                published = maxOf(it.published, heads[log.device] ?: 0),
            )
        }

        folder.makeFolder(epoch)
        folder.create("$epoch/$name", bytes)
        if (folder.get("$epoch/$name")?.contentEquals(bytes) != true) throw SyncException(Problem.ServerAltersFiles)
        putKeyFile(epoch, keyFile)
        return sync()
    }

    /** From the moment its key file is there, the new epoch is the good one. */
    private fun finishPasswordChange() {
        val next = state().next ?: return
        val files = folder.list(next.epoch)
        if (files.orEmpty().any { it.name == KEY_FILE }) {
            update {
                SyncState(
                    epoch = next.epoch,
                    key = next.key,
                    keyFile = next.keyFile,
                    device = it.device,
                    own = next.own,
                    published = it.published,
                    previous = SyncState.Previous(it.epoch, it.key),
                )
            }
        } else {
            if (files != null) folder.delete(next.epoch)
            update { it.copy(next = null) }
        }
    }

    /** Deletes the previous epoch, after reading anything another phone left there at the end. */
    private fun cleanPreviousEpoch() {
        val previous = state().previous ?: return
        val files = folder.list(previous.epoch)
        if (files != null) {
            // The same reading, but looking at the other folder with the other key.
            val memory = MemoryStore(SyncState(previous.epoch, previous.key, keyFile = ""))
            val reader = SyncEngine(log, memory, folder, crypto, now, limits)
            reader.pull(files.mapNotNull(DataFile::of))
            if (reader.updateNeeded) return
            if (reader.received > 0) {
                received += reader.received
                push(dataFiles(folder.list(state().epoch).orEmpty()))
            }
            folder.delete(previous.epoch)
        }
        update { it.copy(previous = null) }
    }

    // ---- Changing the folder ----------------------------------------------------------------

    /** Everything this phone knows, ready to begin in another folder with the same password. */
    class Departure(val state: SyncState, val name: String, val bytes: ByteArray)

    fun prepareDeparture(): Departure {
        val state = state()
        val erasures = log.erasures
        val (name, bytes, heads) = fullCopy(state.epoch, state.key, rescue = true)
        val file = OwnFile(bytes.size.toLong(), crypto.sha256(bytes), now(), pending = false, heads = heads, erasures = erasures)
        return Departure(
            state.elsewhere().copy(own = mapOf(name to file), published = maxOf(state.published, heads[log.device] ?: 0), isArriving = false),
            name, bytes,
        )
    }

    /** Writes [departure] in this folder. Its key file comes last, so until then it holds nothing. */
    fun arrive(departure: Departure) {
        val epoch = departure.state.epoch
        val path = "$epoch/${departure.name}"
        folder.makeFolder(epoch)
        folder.create(path, departure.bytes)
        if (folder.get(path)?.contentEquals(departure.bytes) != true) throw SyncException(Problem.ServerAltersFiles)
        putKeyFile(epoch, Base64.decode(departure.state.keyFile))
    }

    /** Takes back what [arrive] did. */
    fun abandon(epoch: String) = empty(folder, epoch)

    /** What identifies the notice that this folder has now, if any. No two are equal. */
    fun noticeId(epoch: String): String? = folder.get("$epoch/$MOVED_FILE")?.let(crypto::sha256)

    /** After going back to a folder that was left before. A later notice than [id] is still good. */
    fun deleteNotice(epoch: String, id: String) {
        if (noticeId(epoch) == id) folder.delete("$epoch/$MOVED_FILE")
    }

    /** Deletes the epoch, except for the notice of where the data went, if there is one. */
    private fun empty(folder: RemoteFolder, epoch: String) {
        val files = folder.list(epoch) ?: return
        if (files.none { it.name == MOVED_FILE }) {
            folder.delete(epoch)
            folder.deleteIfEmpty()
            return
        }
        // Without its key the folder counts as empty. It goes first, so that being cut off is noticed.
        files.filter { it.name != MOVED_FILE }.sortedBy { it.name != KEY_FILE }.forEach { folder.delete("$epoch/${it.name}") }
    }

    /**
     * Tells the other phones to go to [path]. From this moment the other folder is the good one.
     * If two phones do it at once only the first one counts. Returns whether it is this one.
     */
    fun announceMove(path: List<String>): Boolean {
        val state = state()
        folder.create("${state.epoch}/$MOVED_FILE", format.writeMoved(state.key, state.epoch, path))
        return movedTo() == path
    }

    /** Whether this folder no longer has the epoch of this phone, because everybody has already left it. */
    fun isDeserted(): Boolean = folder.list(state().epoch).orEmpty().none { it.name == KEY_FILE }

    /** Where the data went, or null if they are still here. */
    fun movedTo(): List<String>? {
        val state = state()
        val bytes = folder.get("${state.epoch}/$MOVED_FILE") ?: return null
        return try {
            format.readMoved(state.key, state.epoch, bytes)
        } catch (e: DamagedFileException) {
            // To go on here would leave the data in two places.
            throw SyncException(Problem.Moved, e)
        }
    }

    /** [memory] is what to remember of the folder. When it is null, there is nothing left to do. */
    class Tidied(val memory: SyncState?, val received: Int, val isSomebodyLate: Boolean)

    /**
     * Looks at a folder that was left behind, with what is remembered of it. Whatever another phone
     * wrote there at the end is read. Each phone takes its own files away when it comes to this
     * one, so the folder is deleted when there are none left. If some are, and it has been long or
     * the person [isSure], the notice stays for whoever comes late. From then on it stays in all
     * the folders, because that phone may have to go through any of them.
     */
    fun tidyUp(old: RemoteFolder, memory: SyncState, isSure: Boolean, isSomebodyLate: Boolean): Tidied {
        val all = old.list(memory.epoch) ?: return Tidied(null, 0, isSomebodyLate)
        val files = all.mapNotNull(DataFile::of)
        val store = MemoryStore(memory)
        val reader = SyncEngine(log, store, old, crypto, now, limits)
        reader.pull(files)
        if (reader.received > 0) {
            push(dataFiles(folder.list(state().epoch).orEmpty()))
        }
        // What this version cannot read is only there.
        if (reader.updateNeeded) return Tidied(store.load(), reader.received, isSomebodyLate)
        val (own, others) = files.partition { it.device == memory.device || it.device == log.device }
        // Everything of this phone is here in a full copy that has been checked.
        if (ownFulls().isEmpty()) return Tidied(store.load(), reader.received, isSomebodyLate)
        own.forEach { old.delete("${memory.epoch}/${it.name}") }
        val epochs = old.list().orEmpty().filter { it.isFolder && Epoch.isName(it.name) }.map { it.name }
        if (!isSure) {
            // A phone with an older version of the app may even have changed the password there.
            val areAllHere = others.all { isOlderThan(it.modified, limits.retireAfter) } && epochs.none { it > memory.epoch }
            if (!areAllHere) return Tidied(store.load(), reader.received, isSomebodyLate)
        }
        epochs.filter { it < memory.epoch }.forEach(old::delete)
        val isLeft = isSomebodyLate || others.isNotEmpty() || all.none { it.name == KEY_FILE }
        if (isLeft) {
            empty(old, memory.epoch)
        } else {
            old.delete(memory.epoch)
            old.deleteIfEmpty()
        }
        return Tidied(null, reader.received, isLeft)
    }

    // ---- Copy in a file ---------------------------------------------------------------------

    fun writeCopy(password: String): ByteArray = crypto.sealWithPassword(password, everything(log.heads().filterValues { it > 0 }))

    /** The same for whoever has the key of [publicHalf], or null if there is nothing yet. */
    fun writeCopyFor(publicHalf: String): ByteArray? =
        log.heads().filterValues { it > 0 }.takeIf { it.isNotEmpty() }?.let { crypto.sealFor(publicHalf, everything(it)) }

    private fun everything(heads: Heads) = format.lines(COPY, COPY, heads, allChanges(heads))

    /** Adds what is in the copy to what is on the phone. Returns how many changes were new. */
    fun readCopy(password: String, bytes: ByteArray): Int = restore { crypto.openWithPassword(password, bytes) }

    /** The same with one of [writeCopyFor], whose key comes [locked] with the password. */
    fun readCopy(password: String, locked: ByteArray, bytes: ByteArray): Int =
        restore { crypto.unlockKey(locked, password)?.let { crypto.open(it, bytes) } }

    /** [open] gives null if the password is not the right one. */
    private fun restore(open: () -> Sequence<String>?): Int {
        received = 0
        updateNeeded = false
        try {
            val lines = open() ?: throw SyncException(Problem.WrongPassword)
            val (header, changes) = format.parse(lines, COPY, COPY)
            val head = ownHead()
            if ((header.heads[log.device] ?: 0) > head) log.renewDevice(head)
            receive(changes, HashSet())
        } catch (e: DamagedFileException) {
            throw SyncException(Problem.Damaged(1), e)
        }
        if (updateNeeded) throw SyncException(Problem.UpdateNeeded)
        return received
    }

    private class MemoryStore(private var state: SyncState?) : StateStore {
        override fun load() = state
        override fun save(state: SyncState?) { this.state = state }
    }

    companion object {
        private const val DAY = 24 * 60 * 60 * 1000L
        private const val BATCH = 500
        private const val ATTEMPTS = 3
        private const val COPY = "copy"
    }
}

private fun Heads.join(other: Heads): Heads =
    (keys + other.keys).associateWith { maxOf(this[it] ?: 0, other[it] ?: 0) }
