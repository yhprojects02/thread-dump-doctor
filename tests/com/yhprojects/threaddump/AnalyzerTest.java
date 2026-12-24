package com.yhprojects.threaddump;

import java.util.List;
import java.util.Map;

/**
 * Zero-dependency unit test suite for Thread Dump Doctor.
 */
public final class AnalyzerTest {

    private static int passed = 0;

    public static void main(String[] args) {
        testDeadlockAndLockStormPreset();
        testHikariPoolExhaustionPreset();
        testHealthyBaselinePreset();
        testThreeThreadDeadlockCycle();
        testInvalidInputsThrow();
        testJsonRoundTrip();
        System.out.println("ALL " + passed + " TESTS PASSED.");
    }

    @SuppressWarnings("unchecked")
    private static void testDeadlockAndLockStormPreset() {
        List<Map<String, Object>> presets = Presets.all();
        assertTrue(presets.size() == 3, "Expected 3 built-in presets");
        String dump = (String) presets.get(0).get("dump");
        Map<String, Object> res = DumpAnalyzer.analyze(dump, "deadlock-incident.tdump");

        assertEquals("CRITICAL_INCIDENT", res.get("verdict"), "Deadlock verdict");
        assertTrue((int) res.get("deadlockCount") >= 1, "At least 1 deadlock cycle");
        assertTrue((int) res.get("healthScore") <= 40, "Health score degraded on deadlock");

        List<Map<String, Object>> hotspots = (List<Map<String, Object>>) res.get("lockHotspots");
        assertTrue(!hotspots.isEmpty(), "Expected lock hotspots");
        assertTrue((int) hotspots.get(0).get("waiterCount") >= 2, "Top lock has multiple waiters");

        String md = (String) res.get("markdownReport");
        assertTrue(md.contains("# JVM Thread Dump RCA Brief"), "Markdown header present");
        assertTrue(md.contains("DEADLOCK_CYCLE_1"), "Deadlock finding included in Markdown");
        passed++;
    }

    @SuppressWarnings("unchecked")
    private static void testHikariPoolExhaustionPreset() {
        String dump = (String) Presets.all().get(1).get("dump");
        Map<String, Object> res = DumpAnalyzer.analyze(dump, "hikari-stall.tdump");

        assertEquals("CRITICAL_INCIDENT", res.get("verdict"), "HikariCP exhaustion verdict");
        assertEquals(0, res.get("deadlockCount"), "No deadlock in HikariCP preset");

        List<Map<String, Object>> findings = (List<Map<String, Object>>) res.get("findings");
        boolean hasHikari = findings.stream().anyMatch(f -> "DB_POOL_EXHAUSTION".equals(f.get("id")));
        assertTrue(hasHikari, "Expected DB_POOL_EXHAUSTION finding");
        passed++;
    }

    @SuppressWarnings("unchecked")
    private static void testHealthyBaselinePreset() {
        String dump = (String) Presets.all().get(2).get("dump");
        Map<String, Object> res = DumpAnalyzer.analyze(dump, "healthy-baseline.tdump");

        assertEquals("HEALTHY", res.get("verdict"), "Healthy baseline verdict");
        assertEquals(100, res.get("healthScore"), "Healthy baseline score 100");
        assertEquals(0, res.get("deadlockCount"), "Healthy baseline has 0 deadlocks");
        List<Map<String, Object>> findings = (List<Map<String, Object>>) res.get("findings");
        assertTrue(findings.isEmpty(), "Healthy baseline has no findings");
        passed++;
    }

    @SuppressWarnings("unchecked")
    private static void testThreeThreadDeadlockCycle() {
        String dump = """
                "worker-A" #11 prio=5 tid=0x01 nid=0x11 waiting for monitor entry
                   java.lang.Thread.State: BLOCKED (on object monitor)
                    at com.demo.Svc.stepA(Svc.java:10)
                    - waiting to lock <0x0000000100000002> (a com.demo.LockB)
                    - locked <0x0000000100000001> (a com.demo.LockA)

                "worker-B" #12 prio=5 tid=0x02 nid=0x12 waiting for monitor entry
                   java.lang.Thread.State: BLOCKED (on object monitor)
                    at com.demo.Svc.stepB(Svc.java:20)
                    - waiting to lock <0x0000000100000003> (a com.demo.LockC)
                    - locked <0x0000000100000002> (a com.demo.LockB)

                "worker-C" #13 prio=5 tid=0x03 nid=0x13 waiting for monitor entry
                   java.lang.Thread.State: BLOCKED (on object monitor)
                    at com.demo.Svc.stepC(Svc.java:30)
                    - waiting to lock <0x0000000100000001> (a com.demo.LockA)
                    - locked <0x0000000100000003> (a com.demo.LockC)
                """;
        Map<String, Object> res = DumpAnalyzer.analyze(dump, "three-way.tdump");
        assertEquals(1, res.get("deadlockCount"), "Expected 1 three-way cycle");
        List<List<String>> cycles = (List<List<String>>) res.get("deadlockCycles");
        assertEquals(3, cycles.get(0).size(), "Cycle size should be 3");
        passed++;
    }

    private static void testInvalidInputsThrow() {
        boolean threwEmpty = false;
        try {
            DumpAnalyzer.analyze("   ", "empty.txt");
        } catch (IllegalArgumentException e) {
            threwEmpty = true;
        }
        assertTrue(threwEmpty, "Empty input must throw IllegalArgumentException");

        boolean threwGarbage = false;
        try {
            DumpAnalyzer.analyze("hello world without any thread headers", "noise.txt");
        } catch (IllegalArgumentException e) {
            threwGarbage = true;
        }
        assertTrue(threwGarbage, "Non-jstack input must throw IllegalArgumentException");
        passed++;
    }

    private static void testJsonRoundTrip() {
        String raw = "{\"sourceName\":\"prod-01.tdump\",\"dump\":\"line1\\n\\\"quoted\\\"\\tline2\"}";
        Map<String, Object> parsed = JsonUtil.parseObject(raw);
        assertEquals("prod-01.tdump", parsed.get("sourceName"), "Parsed sourceName");
        assertEquals("line1\n\"quoted\"\tline2", parsed.get("dump"), "Parsed escaped string");
        String serialized = JsonUtil.stringify(parsed);
        assertTrue(serialized.contains("\\\"quoted\\\""), "Serialized escaping");
        passed++;
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("Assertion failed: " + msg);
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("Assertion failed (" + msg + "): expected=" + expected + ", actual=" + actual);
        }
    }
}
