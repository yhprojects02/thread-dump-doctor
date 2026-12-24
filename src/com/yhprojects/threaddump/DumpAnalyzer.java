package com.yhprojects.threaddump;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure Java 17 JVM thread dump analyzer (jstack / jcmd Thread.print / kill -3).
 * Performs wait-for-graph DFS deadlock cycle detection, lock-contention hotspot ranking,
 * thread-pool saturation grouping, stack-signature clustering, and Markdown RCA generation.
 */
public final class DumpAnalyzer {

    private static final Pattern THREAD_HEADER = Pattern.compile("^\"([^\"]+)\"\\s+(.*)$");
    private static final Pattern STATE_LINE = Pattern.compile("^\\s*java\\.lang\\.Thread\\.State:\\s+([A-Z_]+)(?:\\s*\\(([^)]+)\\))?.*$");
    private static final Pattern LOCKED_LINE = Pattern.compile("^\\s*-\\s+locked\\s+<([^>]+)>\\s+\\(a\\s+([^)]+)\\).*$");
    private static final Pattern WAITING_LOCK_LINE = Pattern.compile("^\\s*-\\s+(?:waiting to lock|parking to wait for|waiting on)\\s+<([^>]+)>\\s+\\(a\\s+([^)]+)\\).*$");
    private static final Pattern STACK_FRAME = Pattern.compile("^\\s*at\\s+(.+)$");
    private static final Pattern POOL_NUM_SUFFIX = Pattern.compile("[-_#\\s]+\\d+.*$");

    private DumpAnalyzer() {}

    public static final class ThreadRecord {
        public final String name;
        public final boolean daemon;
        public String state = "UNKNOWN";
        public String stateDetail = "";
        public final List<String> frames = new ArrayList<>();
        public final List<LockRef> locksHeld = new ArrayList<>();
        public LockRef waitingFor = null;
        public String poolName;

        public ThreadRecord(String name, boolean daemon) {
            this.name = name;
            this.daemon = daemon;
            this.poolName = inferPoolName(name);
        }
    }

    public static final class LockRef {
        public final String address;
        public final String className;

        public LockRef(String address, String className) {
            this.address = address;
            this.className = className;
        }
    }

    public static Map<String, Object> analyze(String rawDump, String sourceName) {
        if (rawDump == null || rawDump.isBlank()) {
            throw new IllegalArgumentException("Thread dump text cannot be empty.");
        }

        List<ThreadRecord> threads = parseThreads(rawDump);
        if (threads.isEmpty()) {
            throw new IllegalArgumentException("No JVM thread entries detected. Expected jstack, jcmd Thread.print, or kill -3 format.");
        }

        Map<String, Integer> stateCounts = new LinkedHashMap<>();
        stateCounts.put("RUNNABLE", 0);
        stateCounts.put("BLOCKED", 0);
        stateCounts.put("WAITING", 0);
        stateCounts.put("TIMED_WAITING", 0);
        stateCounts.put("NEW", 0);
        stateCounts.put("TERMINATED", 0);
        stateCounts.put("UNKNOWN", 0);

        int daemonCount = 0;
        for (ThreadRecord t : threads) {
            stateCounts.merge(t.state, 1, Integer::sum);
            if (t.daemon) daemonCount++;
        }

        Map<String, ThreadRecord> lockOwner = new HashMap<>();
        Map<String, String> lockClass = new HashMap<>();
        Map<String, List<ThreadRecord>> lockWaiters = new HashMap<>();

        for (ThreadRecord t : threads) {
            for (LockRef held : t.locksHeld) {
                lockOwner.put(held.address, t);
                lockClass.put(held.address, held.className);
            }
        }
        for (ThreadRecord t : threads) {
            if (t.waitingFor != null) {
                lockClass.putIfAbsent(t.waitingFor.address, t.waitingFor.className);
                lockWaiters.computeIfAbsent(t.waitingFor.address, k -> new ArrayList<>()).add(t);
            }
        }

        Map<String, ThreadRecord> byName = new HashMap<>();
        for (ThreadRecord t : threads) byName.put(t.name, t);

        Map<String, String> waitsOnThread = new HashMap<>();
        for (ThreadRecord t : threads) {
            if (t.waitingFor != null) {
                ThreadRecord owner = lockOwner.get(t.waitingFor.address);
                if (owner != null && !owner.name.equals(t.name)) {
                    waitsOnThread.put(t.name, owner.name);
                }
            }
        }

        List<List<String>> deadlockCycles = detectDeadlockCycles(waitsOnThread);

        List<Map<String, Object>> lockHotspots = new ArrayList<>();
        for (Map.Entry<String, List<ThreadRecord>> e : lockWaiters.entrySet()) {
            String addr = e.getKey();
            List<ThreadRecord> waiters = e.getValue();
            ThreadRecord owner = lockOwner.get(addr);
            int blockedWaiters = 0;
            List<String> waiterNames = new ArrayList<>();
            for (ThreadRecord w : waiters) {
                if ("BLOCKED".equals(w.state)) blockedWaiters++;
                if (waiterNames.size() < 8) waiterNames.add(w.name);
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("address", addr);
            item.put("lockClass", lockClass.getOrDefault(addr, "java.lang.Object"));
            item.put("ownerThread", owner != null ? owner.name : "Unowned / External");
            item.put("ownerState", owner != null ? owner.state : "UNKNOWN");
            item.put("ownerTopFrame", (owner != null && !owner.frames.isEmpty()) ? owner.frames.get(0) : "n/a");
            item.put("waiterCount", waiters.size());
            item.put("blockedCount", blockedWaiters);
            item.put("sampleWaiters", waiterNames);
            lockHotspots.add(item);
        }
        lockHotspots.sort((a, b) -> Integer.compare((int) b.get("waiterCount"), (int) a.get("waiterCount")));

        Map<String, List<ThreadRecord>> pools = new LinkedHashMap<>();
        for (ThreadRecord t : threads) {
            pools.computeIfAbsent(t.poolName, k -> new ArrayList<>()).add(t);
        }
        List<Map<String, Object>> poolSummaries = new ArrayList<>();
        for (Map.Entry<String, List<ThreadRecord>> e : pools.entrySet()) {
            List<ThreadRecord> list = e.getValue();
            int run = 0, blk = 0, wait = 0, twait = 0;
            for (ThreadRecord t : list) {
                switch (t.state) {
                    case "RUNNABLE" -> run++;
                    case "BLOCKED" -> blk++;
                    case "WAITING" -> wait++;
                    case "TIMED_WAITING" -> twait++;
                }
            }
            int activeRatioPct = (int) Math.round(((run + blk) * 100.0) / Math.max(1, list.size()));
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("poolName", e.getKey());
            p.put("total", list.size());
            p.put("runnable", run);
            p.put("blocked", blk);
            p.put("waiting", wait);
            p.put("timedWaiting", twait);
            p.put("busyPct", activeRatioPct);
            poolSummaries.add(p);
        }
        poolSummaries.sort((a, b) -> Integer.compare((int) b.get("total"), (int) a.get("total")));

        Map<String, List<ThreadRecord>> clusters = new LinkedHashMap<>();
        for (ThreadRecord t : threads) {
            String sig = buildStackSignature(t);
            clusters.computeIfAbsent(sig, k -> new ArrayList<>()).add(t);
        }
        List<Map<String, Object>> stackClusters = new ArrayList<>();
        for (Map.Entry<String, List<ThreadRecord>> e : clusters.entrySet()) {
            List<ThreadRecord> group = e.getValue();
            ThreadRecord rep = group.get(0);
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("count", group.size());
            c.put("state", rep.state);
            c.put("topFrame", rep.frames.isEmpty() ? "(no stack frames)" : rep.frames.get(0));
            c.put("frames", rep.frames.subList(0, Math.min(6, rep.frames.size())));
            List<String> names = new ArrayList<>();
            for (int i = 0; i < Math.min(5, group.size()); i++) names.add(group.get(i).name);
            c.put("sampleThreads", names);
            stackClusters.add(c);
        }
        stackClusters.sort((a, b) -> Integer.compare((int) b.get("count"), (int) a.get("count")));

        List<Map<String, Object>> findings = new ArrayList<>();
        if (!deadlockCycles.isEmpty()) {
            for (int i = 0; i < deadlockCycles.size(); i++) {
                List<String> cycle = deadlockCycles.get(i);
                String chain = String.join(" -> ", cycle) + " -> " + cycle.get(0);
                findings.add(finding(
                        "DEADLOCK_CYCLE_" + (i + 1),
                        "CRITICAL",
                        "Circular monitor deadlock detected (" + cycle.size() + " threads)",
                        "Wait-for graph cycle: " + chain + ". None of these threads can make forward progress until the JVM restarts.",
                        "Enforce a strict global lock acquisition ordering across services, or replace nested synchronized blocks with ReentrantLock.tryLock(timeout)."
                ));
            }
        }

        int blockedTotal = stateCounts.getOrDefault("BLOCKED", 0);
        if (blockedTotal >= 3) {
            Map<String, Object> topLock = lockHotspots.isEmpty() ? null : lockHotspots.get(0);
            String lockInfo = topLock != null
                    ? "Top bottleneck lock <" + topLock.get("address") + "> (" + topLock.get("lockClass") + ") held by \"" + topLock.get("ownerThread") + "\" blocking " + topLock.get("waiterCount") + " waiter(s)."
                    : blockedTotal + " threads are in BLOCKED state waiting on monitors.";
            findings.add(finding(
                    "LOCK_CONTENTION_STORM",
                    blockedTotal >= 6 ? "CRITICAL" : "HIGH",
                    "Monitor lock contention storm (" + blockedTotal + " BLOCKED threads)",
                    lockInfo,
                    "Shrink synchronized critical sections, avoid network or database I/O while holding locks, and prefer ConcurrentHashMap or lock striping."
            ));
        }

        int hikariWaiting = 0;
        int socketIoWaiting = 0;
        for (ThreadRecord t : threads) {
            String joined = String.join("\n", t.frames);
            if (joined.contains("HikariPool.getConnection") || joined.contains("HikariDataSource.getConnection")) {
                hikariWaiting++;
            }
            if (joined.contains("SocketInputStream.socketRead0") || joined.contains("NioSocketImpl.read") || joined.contains("sun.nio.ch.Net.poll")) {
                socketIoWaiting++;
            }
        }
        if (hikariWaiting >= 2) {
            findings.add(finding(
                    "DB_POOL_EXHAUSTION",
                    "CRITICAL",
                    "HikariCP database connection pool exhaustion (" + hikariWaiting + " threads waiting)",
                    hikariWaiting + " worker threads are parked inside HikariPool.getConnection() waiting for a free JDBC connection.",
                    "Inspect slow SQL queries holding connections open, verify connection leaks via leakDetectionThreshold, and keep transactions strictly short."
            ));
        }
        if (socketIoWaiting >= 4) {
            findings.add(finding(
                    "DOWNSTREAM_IO_STALL",
                    "HIGH",
                    "Downstream network/JDBC socket stall (" + socketIoWaiting + " threads in socket read)",
                    socketIoWaiting + " RUNNABLE threads are pinned inside blocking socket read calls, consuming worker threads while awaiting remote responses.",
                    "Enforce explicit connect + read timeouts on HTTP clients and JDBC drivers, and isolate slow external calls behind a bulkhead or circuit breaker."
            ));
        }

        for (Map<String, Object> p : poolSummaries) {
            int total = (int) p.get("total");
            int blocked = (int) p.get("blocked");
            int busy = (int) p.get("busyPct");
            String pname = (String) p.get("poolName");
            if (total >= 4 && (blocked >= 2 || busy >= 85) && !pname.startsWith("GC") && !pname.equals("JVM System")) {
                findings.add(finding(
                        "POOL_SATURATION",
                        blocked >= 3 ? "HIGH" : "MEDIUM",
                        "Thread pool saturation in \"" + pname + "\" (" + busy + "% busy)",
                        "Pool \"" + pname + "\" has " + total + " threads (" + p.get("runnable") + " RUNNABLE, " + blocked + " BLOCKED). Requests may queue or time out.",
                        "Profile the dominant stack cluster in this pool and decouple blocking downstream I/O from request-handling threads."
                ));
            }
        }

        int crit = 0, high = 0, med = 0;
        for (Map<String, Object> f : findings) {
            switch ((String) f.get("severity")) {
                case "CRITICAL" -> crit++;
                case "HIGH" -> high++;
                case "MEDIUM" -> med++;
            }
        }
        int score = Math.max(0, 100 - crit * 40 - high * 22 - med * 10);
        String verdict = crit > 0 ? "CRITICAL_INCIDENT" : (high > 0 ? "DEGRADED" : (med > 0 ? "WARN" : "HEALTHY"));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sourceName", sourceName == null || sourceName.isBlank() ? "pasted-thread-dump.txt" : sourceName);
        result.put("verdict", verdict);
        result.put("healthScore", score);
        result.put("totalThreads", threads.size());
        result.put("daemonThreads", daemonCount);
        result.put("deadlockCount", deadlockCycles.size());
        result.put("deadlockCycles", deadlockCycles);
        result.put("stateCounts", stateCounts);
        result.put("findings", findings);
        result.put("lockHotspots", lockHotspots.subList(0, Math.min(12, lockHotspots.size())));
        result.put("pools", poolSummaries.subList(0, Math.min(12, poolSummaries.size())));
        result.put("stackClusters", stackClusters.subList(0, Math.min(10, stackClusters.size())));
        result.put("markdownReport", buildMarkdownReport(result));
        return result;
    }

    private static List<ThreadRecord> parseThreads(String raw) {
        List<ThreadRecord> list = new ArrayList<>();
        String[] lines = raw.replace("\r\n", "\n").split("\n");
        ThreadRecord current = null;

        for (String line : lines) {
            Matcher hm = THREAD_HEADER.matcher(line);
            if (hm.matches() && (line.contains("prio=") || line.contains("tid=") || line.contains("nid=") || line.contains("#"))) {
                String name = hm.group(1);
                boolean daemon = hm.group(2).contains("daemon");
                current = new ThreadRecord(name, daemon);
                list.add(current);
                continue;
            }
            if (current == null) continue;

            Matcher sm = STATE_LINE.matcher(line);
            if (sm.matches()) {
                current.state = sm.group(1);
                current.stateDetail = sm.group(2) != null ? sm.group(2) : "";
                continue;
            }
            Matcher lm = LOCKED_LINE.matcher(line);
            if (lm.matches()) {
                current.locksHeld.add(new LockRef(lm.group(1), lm.group(2)));
                continue;
            }
            Matcher wm = WAITING_LOCK_LINE.matcher(line);
            if (wm.matches()) {
                if (current.waitingFor == null) {
                    current.waitingFor = new LockRef(wm.group(1), wm.group(2));
                }
                continue;
            }
            Matcher fm = STACK_FRAME.matcher(line);
            if (fm.matches()) {
                current.frames.add(fm.group(1).trim());
            }
        }
        return list;
    }

    private static List<List<String>> detectDeadlockCycles(Map<String, String> waitsOn) {
        List<List<String>> cycles = new ArrayList<>();
        Set<String> globalVisited = new HashSet<>();
        Set<String> seenCycleKeys = new HashSet<>();

        for (String start : waitsOn.keySet()) {
            if (globalVisited.contains(start)) continue;
            Map<String, Integer> pathIndex = new LinkedHashMap<>();
            List<String> path = new ArrayList<>();
            String curr = start;
            while (curr != null && !globalVisited.contains(curr)) {
                if (pathIndex.containsKey(curr)) {
                    int idx = pathIndex.get(curr);
                    List<String> cycle = new ArrayList<>(path.subList(idx, path.size()));
                    List<String> sorted = new ArrayList<>(cycle);
                    Collections.sort(sorted);
                    String key = String.join("|", sorted);
                    if (seenCycleKeys.add(key)) {
                        cycles.add(cycle);
                    }
                    break;
                }
                pathIndex.put(curr, path.size());
                path.add(curr);
                curr = waitsOn.get(curr);
            }
            globalVisited.addAll(path);
        }
        return cycles;
    }

    private static String inferPoolName(String threadName) {
        if (threadName.startsWith("GC ") || threadName.startsWith("G1 ")) return "GC Workers";
        if (threadName.equals("Reference Handler") || threadName.equals("Finalizer")
                || threadName.equals("Signal Dispatcher") || threadName.startsWith("C1 Compiler")
                || threadName.startsWith("C2 Compiler")) {
            return "JVM System";
        }
        String cleaned = POOL_NUM_SUFFIX.matcher(threadName).replaceFirst("").trim();
        return cleaned.isEmpty() ? threadName : cleaned;
    }

    private static String buildStackSignature(ThreadRecord t) {
        StringBuilder sb = new StringBuilder(t.state).append("|");
        int limit = Math.min(5, t.frames.size());
        for (int i = 0; i < limit; i++) {
            sb.append(t.frames.get(i)).append(";");
        }
        return sb.toString();
    }

    private static Map<String, Object> finding(String id, String severity, String title, String detail, String remediation) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("severity", severity);
        m.put("title", title);
        m.put("detail", detail);
        m.put("remediation", remediation);
        return m;
    }

    @SuppressWarnings("unchecked")
    private static String buildMarkdownReport(Map<String, Object> res) {
        StringBuilder sb = new StringBuilder();
        sb.append("# JVM Thread Dump RCA Brief\n\n");
        sb.append("- **Source**: `").append(res.get("sourceName")).append("`\n");
        sb.append("- **Verdict**: `").append(res.get("verdict")).append("` (Health Score: **").append(res.get("healthScore")).append("/100**)\n");
        sb.append("- **Threads**: `").append(res.get("totalThreads")).append("` total (`").append(res.get("daemonThreads")).append("` daemon) | **Deadlocks**: `").append(res.get("deadlockCount")).append("`\n\n");

        Map<String, Integer> states = (Map<String, Integer>) res.get("stateCounts");
        sb.append("## Thread State Distribution\n\n");
        sb.append("| RUNNABLE | BLOCKED | WAITING | TIMED_WAITING |\n");
        sb.append("| --- | --- | --- | --- |\n");
        sb.append("| ").append(states.get("RUNNABLE"))
          .append(" | ").append(states.get("BLOCKED"))
          .append(" | ").append(states.get("WAITING"))
          .append(" | ").append(states.get("TIMED_WAITING")).append(" |\n\n");

        List<Map<String, Object>> findings = (List<Map<String, Object>>) res.get("findings");
        sb.append("## Diagnostic Findings (").append(findings.size()).append(")\n\n");
        if (findings.isEmpty()) {
            sb.append("No deadlocks, lock-contention storms, or pool exhaustion detected.\n");
        } else {
            for (Map<String, Object> f : findings) {
                sb.append("### [").append(f.get("severity")).append("] ").append(f.get("title")).append(" (`").append(f.get("id")).append("`)\n");
                sb.append("- **Observation**: ").append(f.get("detail")).append("\n");
                sb.append("- **Remediation**: ").append(f.get("remediation")).append("\n\n");
            }
        }
        return sb.toString();
    }
}
