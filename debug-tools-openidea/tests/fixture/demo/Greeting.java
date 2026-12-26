package demo;

import java.util.List;

public class Greeting {
    public static String hello(String name) { return Suffix.prefix() + name; }
    public static String hello(int number) { return "number " + number; }
    public static List<List<String>> rows(String name) { return List.of(List.of(name, "second")); }
    public static void fail() { throw new IllegalStateException("fixture exception"); }
    public static boolean booleanResult() { return false; }
    public static Boolean boxedResult() { return Boolean.TRUE; }
    public static String stringResult() { return "false"; }
    public static Object ambiguousResult() { return Boolean.FALSE; }
    public static long longResult() { return Long.MAX_VALUE; }
    public static double nonFiniteResult() { return Double.NaN; }
    public static String nullResult() { return null; }
    public static String escapedResult() { return "quoted \"value\"\nnext line"; }
    // Seed only the disposable test agent's real history buffer, without an external database driver.
    public static void recordSqlFixture() throws Exception {
        Class.forName("io.github.future0923.debug.tools.sql.SqlRecentBuffer")
                .getMethod("add", String.class, long.class, String.class, String.class)
                .invoke(null, "select 'sql-history-fixture'", 7L, "fixture-db", "Greeting");
    }

    public static void main(String[] args) throws Exception {
        System.out.println(hello("ready"));
        Thread.currentThread().join();
    }
}
