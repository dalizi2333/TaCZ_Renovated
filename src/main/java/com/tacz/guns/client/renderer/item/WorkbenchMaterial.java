package com.tacz.guns.client.renderer.item;

/** Borrow only the installation token. Texture names and revision numbers can both be reused. */
record WorkbenchMaterial<K>(K target, Object installation) {
    static <K> WorkbenchMaterial<K> capture(K target, Object installation, boolean replacementMesh) {
        if (target == null || installation == null || replacementMesh) return null;
        return new WorkbenchMaterial<>(target, installation);
    }

    K resolve(K current, Object token, boolean replacementMesh, K base, K host) {
        return !replacementMesh && target.equals(current) && installation == token && base != null ? base : host;
    }
}
