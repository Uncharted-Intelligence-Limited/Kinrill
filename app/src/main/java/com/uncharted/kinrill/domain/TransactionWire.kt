package com.uncharted.kinrill.domain

import com.funkatronics.encoders.Base58
import java.math.BigInteger
import java.security.MessageDigest

internal data class WireInstruction(val program: String, val accounts: List<String?>, val data: ByteArray)
internal data class WireTransaction(
    val signers: List<String>,
    val instructions: List<WireInstruction>,
    val messageHash: String,
    val recentBlockhash: String,
)
internal data class VaultMessage(val signer: String, val instructions: List<WireInstruction>)

private data class CompiledInstruction(val programIndex: Int, val accountIndexes: List<Int>, val data: ByteArray) {
    fun resolve(keys: List<String>, loaded: Int = 0): WireInstruction {
        require(accountIndexes.all { it < keys.size + loaded }) { "The transaction references an unknown account." }
        return WireInstruction(keys.getOrNull(programIndex) ?: error("Unexpected transaction program."),
            accountIndexes.map(keys::getOrNull), data)
    }
}

internal fun decodeWalletTransaction(bytes: ByteArray, permitLookups: Boolean): WireTransaction {
    require(bytes.size in 80..1232) { "The transaction size is invalid." }
    val reader = WireReader(bytes)
    val signatures = reader.shortVec()
    require(signatures in 1..2 && reader.take(64).all { it == 0.toByte() }) { "Unexpected fee payer signature." }
    reader.take((signatures - 1) * 64)
    val messageStart = reader.position
    require(reader.byte() == 0x80 && reader.byte() == signatures) { "Expected a Solana v0 transaction." }
    val readOnlySigners = reader.byte()
    val readOnlyAccounts = reader.byte()
    val count = reader.shortVec()
    require(readOnlySigners < signatures && count in signatures..64 && readOnlyAccounts <= count - signatures) {
        "The transaction account header is invalid."
    }
    val keys = List(count) { reader.key() }
    require(keys.distinct().size == keys.size) { "The transaction contains duplicate accounts." }
    val recentBlockhash = reader.key()
    val instructionCount = reader.shortVec()
    require(instructionCount in 1..12) { "Unexpected number of transaction instructions." }
    val instructions = List(instructionCount) {
        val program = reader.byte()
        val accounts = reader.shortVec().also { require(it <= 256) }
        CompiledInstruction(program, List(accounts) { reader.byte() }, reader.take(reader.shortVec()))
    }
    val lookupCount = reader.shortVec()
    require(lookupCount in 0..4 && (lookupCount == 0 || permitLookups)) { "Unexpected address lookup tables." }
    var loaded = 0
    repeat(lookupCount) {
        reader.take(32)
        val writable = reader.shortVec()
        reader.take(writable)
        val readonly = reader.shortVec()
        reader.take(readonly)
        loaded += writable + readonly
    }
    require(keys.size + loaded <= 256) { "The transaction has too many accounts." }
    reader.requireEnd()
    val messageHash = sha256(bytes.copyOfRange(messageStart, bytes.size))
    return WireTransaction(keys.take(signatures), instructions.map { it.resolve(keys, loaded) }, messageHash, recentBlockhash)
}

internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()

internal fun decodeVaultMessage(bytes: ByteArray): VaultMessage {
    val reader = WireReader(bytes)
    require(reader.byte() == 1 && reader.byte() == 1) { "Unexpected Squads vault signers." }
    val writable = reader.byte()
    val count = reader.byte()
    require(count in 2..64 && writable < count) { "The vault account header is invalid." }
    val keys = List(count) { reader.key() }
    require(keys.distinct().size == keys.size) { "The vault message contains duplicate accounts." }
    val instructionCount = reader.byte()
    require(instructionCount in 1..16) { "Unexpected number of vault instructions." }
    val instructions = List(instructionCount) {
        CompiledInstruction(reader.byte(), List(reader.byte()) { reader.byte() }, reader.take(reader.u16())).resolve(keys)
    }
    require(reader.byte() == 0) { "Unexpected lookup tables in the vault message." }
    reader.requireEnd()
    return VaultMessage(keys.first(), instructions)
}

internal class WireReader(private val source: ByteArray) {
    private var offset = 0
    val position: Int get() = offset

    fun byte() = take(1)[0].toInt() and 255
    fun key() = Base58.encodeToString(take(32))
    fun u16() = byte() or (byte() shl 8)
    fun u32() = u16().toLong() or (u16().toLong() shl 16)
    fun u64() = BigInteger(1, take(8).reversedArray())

    fun take(size: Int): ByteArray {
        require(size >= 0 && size <= source.size - offset) { "The transaction is truncated." }
        return source.copyOfRange(offset, offset + size).also { offset += size }
    }

    fun length(max: Int): Int = u32().also { require(it <= max) { "Unexpected transaction field length." } }.toInt()

    fun optionalMemo() {
        when (byte()) {
            0 -> Unit
            1 -> take(length(source.size))
            else -> error("Invalid transaction memo.")
        }
    }

    fun shortVec(): Int {
        var value = 0
        for (shift in 0..14 step 7) {
            val next = byte()
            value = value or ((next and 127) shl shift)
            if (next and 128 == 0) {
                require(value <= 65_535 && (shift == 0 || next != 0)) { "Invalid short-vector length." }
                return value
            }
        }
        error("Invalid short-vector length.")
    }

    fun requireEnd() {
        require(offset == source.size) { "The transaction contains unexpected trailing data." }
    }
}
