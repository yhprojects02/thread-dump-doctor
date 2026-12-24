package com.yhprojects.threaddump;

import java.util.*;

/**
 * Built-in realistic jstack thread dump scenarios for quick onboarding.
 */
public final class Presets {

    private Presets() {}

    public static List<Map<String, Object>> all() {
        List<Map<String, Object>> list = new ArrayList<>();

        list.add(preset(
                "deadlock-and-contention",
                "Circular Deadlock & HTTP Pool Lock Storm",
                "Two settlement threads deadlocked on AccountLedger & InventoryLock, plus 5 Tomcat HTTP workers BLOCKED behind them.",
                """
                2026-12-24 10:14:02
                Full thread dump OpenJDK 64-Bit Server VM (17.0.21+11 mixed mode):

                "settlement-worker-1" #41 prio=5 os_prio=0 tid=0x00007f8a1c001000 nid=0x1a01 waiting for monitor entry
                   java.lang.Thread.State: BLOCKED (on object monitor)
                \tat com.easyflow.ledger.InventoryService.reserveStock(InventoryService.java:88)
                \t- waiting to lock <0x000000071a002200> (a com.easyflow.ledger.InventoryLock)
                \tat com.easyflow.ledger.OrderSettlement.finalizeTransfer(OrderSettlement.java:142)
                \t- locked <0x000000071a001100> (a com.easyflow.ledger.AccountLedger)
                \tat java.util.concurrent.ThreadPoolExecutor.runWorker(ThreadPoolExecutor.java:1136)

                "settlement-worker-2" #42 prio=5 os_prio=0 tid=0x00007f8a1c002000 nid=0x1a02 waiting for monitor entry
                   java.lang.Thread.State: BLOCKED (on object monitor)
                \tat com.easyflow.ledger.AccountService.debitBalance(AccountService.java:64)
                \t- waiting to lock <0x000000071a001100> (a com.easyflow.ledger.AccountLedger)
                \tat com.easyflow.ledger.InventoryService.reconcileAndDebit(InventoryService.java:115)
                \t- locked <0x000000071a002200> (a com.easyflow.ledger.InventoryLock)
                \tat java.util.concurrent.ThreadPoolExecutor.runWorker(ThreadPoolExecutor.java:1136)

                "http-nio-8080-exec-1" #51 daemon prio=5 tid=0x00007f8a1c010000 nid=0x1b01 waiting for monitor entry
                   java.lang.Thread.State: BLOCKED (on object monitor)
                \tat com.easyflow.ledger.AccountService.getSnapshot(AccountService.java:41)
                \t- waiting to lock <0x000000071a001100> (a com.easyflow.ledger.AccountLedger)
                \tat com.easyflow.api.OrderController.checkout(OrderController.java:93)

                "http-nio-8080-exec-2" #52 daemon prio=5 tid=0x00007f8a1c011000 nid=0x1b02 waiting for monitor entry
                   java.lang.Thread.State: BLOCKED (on object monitor)
                \tat com.easyflow.ledger.AccountService.getSnapshot(AccountService.java:41)
                \t- waiting to lock <0x000000071a001100> (a com.easyflow.ledger.AccountLedger)
                \tat com.easyflow.api.OrderController.checkout(OrderController.java:93)

                "http-nio-8080-exec-3" #53 daemon prio=5 tid=0x00007f8a1c012000 nid=0x1b03 waiting for monitor entry
                   java.lang.Thread.State: BLOCKED (on object monitor)
                \tat com.easyflow.ledger.AccountService.getSnapshot(AccountService.java:41)
                \t- waiting to lock <0x000000071a001100> (a com.easyflow.ledger.AccountLedger)
                \tat com.easyflow.api.OrderController.checkout(OrderController.java:93)

                "http-nio-8080-exec-4" #54 daemon prio=5 tid=0x00007f8a1c013000 nid=0x1b04 waiting for monitor entry
                   java.lang.Thread.State: BLOCKED (on object monitor)
                \tat com.easyflow.ledger.AccountService.getSnapshot(AccountService.java:41)
                \t- waiting to lock <0x000000071a001100> (a com.easyflow.ledger.AccountLedger)
                \tat com.easyflow.api.OrderController.checkout(OrderController.java:93)

                "http-nio-8080-exec-5" #55 daemon prio=5 tid=0x00007f8a1c014000 nid=0x1b05 runnable
                   java.lang.Thread.State: RUNNABLE
                \tat java.net.SocketInputStream.socketRead0(Native Method)
                \tat org.postgresql.core.PGStream.receiveChar(PGStream.java:453)
                \tat com.easyflow.api.HealthController.ping(HealthController.java:21)

                "GC Thread#0" os_prio=0 tid=0x00007f8a10001000 nid=0x101 runnable
                   java.lang.Thread.State: RUNNABLE
                """
        ));

        list.add(preset(
                "hikaricp-exhaustion",
                "HikariCP Pool Exhaustion & Slow JDBC Read",
                "Zero deadlocks, but 4 HTTP workers are parked inside HikariPool.getConnection() while 4 threads stall in PostgreSQL socketRead0.",
                """
                2026-12-24 10:22:18
                Full thread dump OpenJDK 64-Bit Server VM (17.0.21+11 mixed mode):

                "http-nio-8080-exec-1" #61 daemon prio=5 tid=0x00007f8b01 nid=0x2a01 waiting on condition
                   java.lang.Thread.State: TIMED_WAITING (parking)
                \tat jdk.internal.misc.Unsafe.park(Native Method)
                \t- parking to wait for <0x000000072b110000> (a java.util.concurrent.SynchronousQueue$TransferStack)
                \tat com.zaxxer.hikari.pool.HikariPool.getConnection(HikariPool.java:181)
                \tat com.zaxxer.hikari.HikariDataSource.getConnection(HikariDataSource.java:100)
                \tat com.easyflow.billing.InvoiceRepo.findUnpaid(InvoiceRepo.java:58)

                "http-nio-8080-exec-2" #62 daemon prio=5 tid=0x00007f8b02 nid=0x2a02 waiting on condition
                   java.lang.Thread.State: TIMED_WAITING (parking)
                \tat jdk.internal.misc.Unsafe.park(Native Method)
                \t- parking to wait for <0x000000072b110000> (a java.util.concurrent.SynchronousQueue$TransferStack)
                \tat com.zaxxer.hikari.pool.HikariPool.getConnection(HikariPool.java:181)
                \tat com.zaxxer.hikari.HikariDataSource.getConnection(HikariDataSource.java:100)
                \tat com.easyflow.billing.InvoiceRepo.findUnpaid(InvoiceRepo.java:58)

                "http-nio-8080-exec-3" #63 daemon prio=5 tid=0x00007f8b03 nid=0x2a03 waiting on condition
                   java.lang.Thread.State: TIMED_WAITING (parking)
                \tat jdk.internal.misc.Unsafe.park(Native Method)
                \t- parking to wait for <0x000000072b110000> (a java.util.concurrent.SynchronousQueue$TransferStack)
                \tat com.zaxxer.hikari.pool.HikariPool.getConnection(HikariPool.java:181)
                \tat com.zaxxer.hikari.HikariDataSource.getConnection(HikariDataSource.java:100)
                \tat com.easyflow.billing.InvoiceRepo.findUnpaid(InvoiceRepo.java:58)

                "http-nio-8080-exec-4" #64 daemon prio=5 tid=0x00007f8b04 nid=0x2a04 waiting on condition
                   java.lang.Thread.State: TIMED_WAITING (parking)
                \tat jdk.internal.misc.Unsafe.park(Native Method)
                \t- parking to wait for <0x000000072b110000> (a java.util.concurrent.SynchronousQueue$TransferStack)
                \tat com.zaxxer.hikari.pool.HikariPool.getConnection(HikariPool.java:181)
                \tat com.zaxxer.hikari.HikariDataSource.getConnection(HikariDataSource.java:100)
                \tat com.easyflow.billing.InvoiceRepo.findUnpaid(InvoiceRepo.java:58)

                "report-worker-1" #71 prio=5 tid=0x00007f8b11 nid=0x2b01 runnable
                   java.lang.Thread.State: RUNNABLE
                \tat java.net.SocketInputStream.socketRead0(Native Method)
                \tat org.postgresql.core.PGStream.receiveChar(PGStream.java:453)
                \tat com.easyflow.billing.TaxExportService.runFullTableScan(TaxExportService.java:204)

                "report-worker-2" #72 prio=5 tid=0x00007f8b12 nid=0x2b02 runnable
                   java.lang.Thread.State: RUNNABLE
                \tat java.net.SocketInputStream.socketRead0(Native Method)
                \tat org.postgresql.core.PGStream.receiveChar(PGStream.java:453)
                \tat com.easyflow.billing.TaxExportService.runFullTableScan(TaxExportService.java:204)

                "report-worker-3" #73 prio=5 tid=0x00007f8b13 nid=0x2b03 runnable
                   java.lang.Thread.State: RUNNABLE
                \tat java.net.SocketInputStream.socketRead0(Native Method)
                \tat org.postgresql.core.PGStream.receiveChar(PGStream.java:453)
                \tat com.easyflow.billing.TaxExportService.runFullTableScan(TaxExportService.java:204)

                "report-worker-4" #74 prio=5 tid=0x00007f8b14 nid=0x2b04 runnable
                   java.lang.Thread.State: RUNNABLE
                \tat java.net.SocketInputStream.socketRead0(Native Method)
                \tat org.postgresql.core.PGStream.receiveChar(PGStream.java:453)
                \tat com.easyflow.billing.TaxExportService.runFullTableScan(TaxExportService.java:204)
                """
        ));

        list.add(preset(
                "healthy-baseline",
                "Healthy Spring Boot Service Baseline",
                "Idle Tomcat and Kafka consumer pools with zero blocked threads, zero deadlocks, and 100/100 health score.",
                """
                2026-12-24 10:30:00
                Full thread dump OpenJDK 64-Bit Server VM (17.0.21+11 mixed mode):

                "http-nio-8080-exec-1" #31 daemon prio=5 tid=0x00007f8c01 nid=0x3a01 waiting on condition
                   java.lang.Thread.State: WAITING (parking)
                \tat jdk.internal.misc.Unsafe.park(Native Method)
                \tat java.util.concurrent.LinkedBlockingQueue.take(LinkedBlockingQueue.java:435)
                \tat org.apache.tomcat.util.threads.ThreadPoolExecutor.getTask(ThreadPoolExecutor.java:1062)

                "http-nio-8080-exec-2" #32 daemon prio=5 tid=0x00007f8c02 nid=0x3a02 waiting on condition
                   java.lang.Thread.State: WAITING (parking)
                \tat jdk.internal.misc.Unsafe.park(Native Method)
                \tat java.util.concurrent.LinkedBlockingQueue.take(LinkedBlockingQueue.java:435)
                \tat org.apache.tomcat.util.threads.ThreadPoolExecutor.getTask(ThreadPoolExecutor.java:1062)

                "http-nio-8080-exec-3" #33 daemon prio=5 tid=0x00007f8c03 nid=0x3a03 runnable
                   java.lang.Thread.State: RUNNABLE
                \tat com.easyflow.api.CatalogController.listItems(CatalogController.java:47)

                "kafka-consumer-1" #41 daemon prio=5 tid=0x00007f8c11 nid=0x3b01 runnable
                   java.lang.Thread.State: RUNNABLE
                \tat org.apache.kafka.clients.consumer.KafkaConsumer.poll(KafkaConsumer.java:1236)

                "Reference Handler" #2 daemon prio=10 tid=0x00007f8c91 nid=0x3c01 runnable
                   java.lang.Thread.State: RUNNABLE
                """
        ));

        return list;
    }

    private static Map<String, Object> preset(String id, String name, String summary, String dump) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("summary", summary);
        m.put("dump", dump);
        return m;
    }
}
