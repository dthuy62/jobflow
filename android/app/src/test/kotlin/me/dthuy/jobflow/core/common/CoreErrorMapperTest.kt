package me.dthuy.jobflow.core.common

import android.database.SQLException
import android.database.sqlite.SQLiteFullException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CoreErrorMapperTest {
    @Test
    fun `a SQLite failure maps to StorageUnavailable`() {
        assertEquals(DataSourceError.StorageUnavailable, CoreErrorMapper.map(SQLException()))
    }

    @Test
    fun `a full database maps to StorageFull`() {
        assertEquals(DataSourceError.StorageFull, CoreErrorMapper.map(SQLiteFullException()))
    }

    @Test
    fun `a full disk means StorageFull whichever source wrote`() {
        val fromAFile = IOException("write failed: ENOSPC (No space left on device)")

        assertEquals(DataSourceError.StorageFull, CoreErrorMapper.map(fromAFile))
    }

    @Test
    fun `another IO failure maps to StorageUnavailable`() {
        assertEquals(DataSourceError.StorageUnavailable, CoreErrorMapper.map(IOException("read failed")))
    }

    @Test
    fun `no host or a timeout maps to NetworkUnavailable`() {
        assertEquals(DataSourceError.NetworkUnavailable, CoreErrorMapper.map(UnknownHostException()))
        assertEquals(DataSourceError.NetworkUnavailable, CoreErrorMapper.map(SocketTimeoutException()))
    }

    @Test
    fun `cancellation is rethrown`() {
        assertThrows(CancellationException::class.java) { CoreErrorMapper.map(CancellationException()) }
    }

    @Test
    fun `unexpected exception is rethrown in debug`() {
        assertThrows(IllegalStateException::class.java) { CoreErrorMapper.map(IllegalStateException()) }
    }
}
