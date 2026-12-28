package com.tglabs.spotivibe.data

import com.atilika.kuromoji.buffer.StringValueMapBuffer
import com.atilika.kuromoji.buffer.TokenInfoBuffer
import com.atilika.kuromoji.buffer.WordIdMap
import com.atilika.kuromoji.dict.CharacterDefinitions
import com.atilika.kuromoji.dict.ConnectionCosts
import com.atilika.kuromoji.dict.InsertedDictionary
import com.atilika.kuromoji.dict.TokenInfoDictionary
import com.atilika.kuromoji.dict.UnknownDictionary
import com.atilika.kuromoji.ipadic.Tokenizer
import com.atilika.kuromoji.trie.DoubleArrayTrie
import com.atilika.kuromoji.util.ResourceResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tokenizer yang setara dengan `Tokenizer.Builder().build()`, dengan kamus dari
 * berkas `.xz`. Kegagalan bagian mana pun membatalkan sisanya dan dilempar.
 */
internal suspend fun loadIpadicTokenizer(resources: XzResources): Tokenizer =
    withContext(Dispatchers.IO) { XzTokenizerBuilder(resources).load() }

/**
 * Urutan `launch` mengikuti ukuran, terbesar dulu: berkas kecil mengisi core
 * yang menganggur di akhir.
 */
private class XzTokenizerBuilder(private val resources: XzResources) : Tokenizer.Builder() {

    suspend fun load(): Tokenizer {
        coroutineScope {
            launch { tokenInfoDictionary = XzTokenInfoDictionary().apply { load(resources) } }
            launch { doubleArrayTrie = DoubleArrayTrie.newInstance(resources.only(DoubleArrayTrie.DOUBLE_ARRAY_TRIE_FILENAME)) }
            launch { connectionCosts = ConnectionCosts.newInstance(resources.only(ConnectionCosts.CONNECTION_COSTS_FILENAME)) }
            launch { loadUnknownWords() }
        }
        penalties = DEFAULT_PENALTIES
        insertedDictionary = InsertedDictionary(totalFeatures)
        return build()
    }

    /** `unknownDictionary` memegang `characterDefinitions`, jadi keduanya berurutan. */
    private suspend fun loadUnknownWords() {
        val characters = CharacterDefinitions.newInstance(resources.only(CharacterDefinitions.CHARACTER_DEFINITIONS_FILENAME))
        characterDefinitions = characters
        unknownDictionary = UnknownDictionary.newInstance(
            resources.only(UnknownDictionary.UNKNOWN_DICTIONARY_FILENAME),
            characters,
            totalFeatures,
        )
    }

    /** Dipanggil `build()`. Semua kamus sudah diisi [load]. */
    override fun loadDictionaries() = Unit

    private companion object {
        /**
         * Bawaan `Tokenizer.Builder`, yang field-nya private: batas panjang dan
         * penalti kanji, lalu batas panjang dan penalti huruf lain.
         */
        val DEFAULT_PENALTIES = listOf(2, 3000, 7, 1700)
    }
}

private class XzTokenInfoDictionary : TokenInfoDictionary() {

    suspend fun load(resources: XzResources) = coroutineScope {
        launch { tokenInfoBuffer = TokenInfoBuffer(resources.open(TOKEN_INFO_DICTIONARY_FILENAME)) }
        launch { stringValues = StringValueMapBuffer(resources.open(FEATURE_MAP_FILENAME)) }
        launch { wordIdMap = WordIdMap(resources.open(TARGETMAP_FILENAME)) }
        launch { posValues = StringValueMapBuffer(resources.open(POS_MAP_FILENAME)) }
    }
}

/** Resolver untuk `newInstance()` yang hanya meminta satu berkas, [name]. */
private suspend fun XzResources.only(name: String): ResourceResolver {
    val content = open(name)
    return ResourceResolver { content }
}
