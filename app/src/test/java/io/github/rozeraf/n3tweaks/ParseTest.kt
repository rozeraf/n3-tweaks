package io.github.rozeraf.n3tweaks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParseTest {
    @Test
    fun battery() {
        val s = parseBattery(
            """
  Estimated battery capacity: 5258 mAh
  Time on battery: 2h 6m 41s 177ms (87,4%) realtime, 1h 24m 46s 129ms (66,9%) uptime
  Time on battery screen off: 1h 14m 14s 149ms (58,6%) realtime, 32m 19s 102ms (25,5%) uptime
  Screen off discharge: 83.0 mAh
  Screen on discharge: 653 mAh
  Screen on: 52m 27s 28ms (41,4%) 30x, Interactive: 51m 29s 572ms (40,6%)
    screen: 120 apps: 0
      screen: 119 apps: 0
  UID 1000: 45.0 fg: 0.00242 (55ms) bg: 45.0 cached: 0.00121 (27ms)
  UID u0a343: 30.8 fg: 23.2 (13m 8s 985ms) bg: 6.01 (458ms) cached: 1.56 (1h 32m 59s 927ms)
  Wake lock 1000 GlyphToyController: 26m 12s 612ms (0 times) max=1583265 actual=1583265 realtime
  Wake lock u0a308 *job*r/com.exteragram.messenger/org.telegram.messenger.KeepAliveJob: 1m 7s 583ms (2 times) max=58516
            """,
        )
        assertEquals(5258.0, s.capacity, 0.0)
        assertEquals(3_147_028L, s.screenOnMs)
        assertEquals(4_454_149L, s.screenOffMs)
        assertEquals(120.0, s.screen, 0.0)
        assertEquals(1.28, s.offPerHour!!, 0.01)
        assertEquals(listOf(1000, 10343), s.uids.map { it.uid })
        assertEquals(7.6, s.uids[1].background, 0.001)
        assertEquals(WakeLock(1000, "GlyphToyController", 1_572_612), s.locks[0])
        assertEquals(10308, s.locks[1].uid)
    }

    @Test
    fun memory() {
        val m = parseMemory(
            """
MemTotal:       15554668 kB
MemAvailable:    9459060 kB
## lru
  #92: fg       BFGS ---NFUATI 4372:com.nothing.launcher/u0a218 act:activities|recents
  #84: cch  + 5 CEM  --------- 31648:com.xiaomi.wearable:widgetProvider/u0a299
  #79: svc      SVC  --------I 26587:com.xiaomi.wearable/u0a299
## pss
Total PSS by process:
    538,706K: system (pid 2732)
    269,823K: com.nothing.launcher (pid 4372 / activities)
     70,007K: com.xiaomi.wearable (pid 26587)
     20,000K: com.xiaomi.wearable:widgetProvider (pid 31648)

Total PSS by OOM adjustment:
    999,999K: Native
     ZRAM:   648,808K physical used for 1,605,392K in swap (12,582,908K total swap)
            """,
        )
        assertEquals(9_459_060L, m.availableKb)
        assertEquals(648_808L, m.zramKb)
        assertEquals(
            listOf(ProcState.SYSTEM, ProcState.VISIBLE, ProcState.BACKGROUND, ProcState.CACHED),
            m.procs.map { it.state },
        )
        assertEquals(269_823L, m.procs[1].kb)
    }

    @Test
    fun dexopt() {
        val d = parseDexopt(
            """
  [com.discord]
    path: /data/app/base.apk
      arm64: [status=speed] [reason=cmdline] [primary-abi]
  [com.chess]
      arm64: [status=verify] [reason=vdex-dm] [primary-abi]
      arm64: [status=unknown] [reason=unknown]
            """,
        )
        assertEquals(mapOf("com.discord" to "speed", "com.chess" to "verify"), d)
    }

    @Test
    fun games() {
        val text = """
[Name:com.chess Modes: {4=[Game Mode:4,Scaling:-1.0,Use Angle:false,Fps:120,Loading Boost Duration:-1]}]
[Name:com.other Modes: {4=[Game Mode:4,Scaling:-1.0,Use Angle:false,Fps:60,Loading Boost Duration:-1]}]
        """
        assertEquals(setOf("com.chess"), parseGames(text, 120))
    }

    @Test
    fun durations() {
        assertEquals(93_784_005L, parseDuration("1d 2h 3m 4s 5ms"))
        assertEquals(0L, parseDuration(""))
    }

    @Test
    fun shortSessionHasNoRate() {
        val s = parseBattery("  Estimated battery capacity: 5258 mAh\n  Screen on: 9m 59s 0ms (99%)\n  Screen on discharge: 100 mAh")
        assertNull(s.onPerHour)
    }

    // what the screens get when a command fails
    @Test
    fun emptyOutput() {
        val b = parseBattery("")
        assertEquals(0.0, b.capacity, 0.0)
        assertNull(b.offPerHour)
        assertTrue(b.uids.isEmpty() && b.locks.isEmpty())
        val m = parseMemory("")
        assertEquals(0L, m.totalKb)
        assertTrue(m.procs.isEmpty())
        assertTrue(parseDexopt("").isEmpty())
        assertTrue(parseGames("", 120).isEmpty())
    }
}
