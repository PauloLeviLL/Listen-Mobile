package com.paulolevill.listen.mobile.data.auth

class FakeTokenStore(
    initialSession: StoredAuthSession? = null
) : TokenStore {

    @Volatile
    var stored: StoredAuthSession? = null
        private set

    init {
        stored = initialSession
    }

    @Volatile
    var saveCalls = 0
        private set

    @Volatile
    var loadCalls = 0
        private set

    @Volatile
    var clearCalls = 0
        private set

    @Volatile
    var failSave = false

    @Volatile
    var failClear = false

    @Volatile
    var throwOnLoad = false

    @Volatile
    var clearResult: RemovalResult = RemovalResult.CONFIRMED

    @Volatile
    var saveFailure: Exception? = null

    @Volatile
    var loadFailure: Exception? = null

    @Volatile
    var clearFailure: Exception? = null

    @Volatile
    var onSave: (() -> Unit)? = null

    @Volatile
    var onLoad: (() -> Unit)? = null

    @Volatile
    var onClear: (() -> Unit)? = null

    @Volatile
    var lastSaveThread: Thread? = null
        private set

    @Volatile
    var lastLoadThread: Thread? = null
        private set

    @Volatile
    var lastClearThread: Thread? = null
        private set

    override fun save(session: StoredAuthSession) {
        lastSaveThread = Thread.currentThread()
        saveCalls++
        onSave?.invoke()
        saveFailure?.let { throw it }
        if (failSave) throw TokenPersistenceException("save failure")
        stored = session
    }

    override fun load(): StoredAuthSession? {
        lastLoadThread = Thread.currentThread()
        loadCalls++
        onLoad?.invoke()
        loadFailure?.let { throw it }
        if (throwOnLoad) throw IllegalStateException("corrupted storage")
        return stored
    }

    override fun clear(): RemovalResult {
        lastClearThread = Thread.currentThread()
        clearCalls++
        onClear?.invoke()
        clearFailure?.let { throw it }
        if (failClear) return RemovalResult.FAILED

        val result = clearResult
        if (result == RemovalResult.CONFIRMED) {
            stored = null
        }
        return result
    }
}
