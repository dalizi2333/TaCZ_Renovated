package com.tacz.guns.client.renderer.item;

/** Standalone regression for the workbench's extraction-to-submission contract. No game or GL needed. */
public final class WorkbenchMaterialTest {
    private static final String A = "flywheel:instance/a", B = "flywheel:instance/b", CONTENT = "fwprobe:gear";
    private static final String BASE = "recycled_base", HOST = "host";

    public static void main(String[] args) {
        var first = new String("installation");
        var next = new String("installation"); // Equal by value. Never the same grant.
        var old = WorkbenchMaterial.capture(A, first, false);
        check(old != null, "expected a material preview");
        check(BASE.equals(old.resolve(new String(A), first, false, BASE, HOST)), "copied stack");
        check(HOST.equals(old.resolve(B, first, false, BASE, HOST)), "other instance");
        check(HOST.equals(old.resolve(CONTENT, first, false, BASE, HOST)), "instance to content fallback");
        check(HOST.equals(old.resolve(A, null, false, null, HOST)), "revoked before submit");
        check(HOST.equals(old.resolve(A, next, false, BASE, HOST)), "reinstalled with recycled texture");
        check(HOST.equals(old.resolve(A, first, true, BASE, HOST)), "model replacement before submit");
        var mesh = WorkbenchMaterial.capture(A, first, true);
        check(mesh.matches(new String(A), first, true), "matching model grant");
        check(!mesh.matches(B, first, true), "model on other instance");
        check(!mesh.matches(A, next, true), "model rebound before submit");
        check(!mesh.matches(A, first, false), "model to material");
        check(!mesh.matches(A, null, true), "model revoked before submit");
        check(HOST.equals(mesh.resolve(A, first, true, BASE, HOST)), "replacement texture on host geometry");
        check(HOST.equals(mesh.resolve(A, first, false, BASE, HOST)), "stale model used as material");
        check(WorkbenchMaterial.capture(A, null, false) == null, "missing grant");
        var fresh = WorkbenchMaterial.capture(A, next, false);
        check(BASE.equals(fresh.resolve(A, next, false, BASE, HOST)), "fresh extraction");
        var plain = WorkbenchMaterial.capture(CONTENT, first, false);
        check(BASE.equals(plain.resolve(CONTENT, first, false, BASE, HOST)), "unmarked gun");
        check(HOST.equals(plain.resolve(A, first, false, BASE, HOST)), "content to instance fallback");
        System.out.println("Workbench material checks passed");
    }

    private static void check(boolean result, String scenario) {
        if (!result) throw new AssertionError(scenario);
    }
}
