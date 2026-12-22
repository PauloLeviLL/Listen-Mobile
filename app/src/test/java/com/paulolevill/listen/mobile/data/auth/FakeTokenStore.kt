package com.paulolevill.listen.mobile.data.auth

class FakeTokenStore : TokenStore {

    var stored: StoredAuthSession? = null
        private set

    var saveCalls = 0
        private set

    var clearCalls = 0
        private set

    var failSave = false

    var failClear = false

    var throwOnLoad = false

    override fun save(session: StoredAuthSession) {
        if (failSave) throw IllegalStateException("save failure")
        saveCalls++
        stored = session
    }

    override fun load(): StoredAuthSession? {
        if (throwOnLoad) throw IllegalStateException("corrupted storage")
        return stored
    }

    override fun clear() {
        if (failClear) throw IllegalStateException("clear failure")
        clearCalls++
        stored = null
    }
}