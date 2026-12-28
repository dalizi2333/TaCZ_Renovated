package com.tacz.guns.client.renderer.item;

/** Borrow only the installation token. Texture names and revision numbers can both be reused. */
record WorkbenchMaterial<K>(K target, Object installation, boolean replacementMesh) {
    static <K> WorkbenchMaterial<K> capture(K target, Object installation, boolean replacementMesh) {
        if (target == null || installation == null) return null;
        return new WorkbenchMaterial<>(target, installation, replacementMesh);
    }

    boolean matches(K current, Object token, boolean mesh) {
        return replacementMesh == mesh && target.equals(current) && installation == token;
    }

    K resolve(K current, Object token, boolean replacementMesh, K base, K host) {
        return !replacementMesh && matches(current, token, false) && base != null ? base : host;
    }
}
