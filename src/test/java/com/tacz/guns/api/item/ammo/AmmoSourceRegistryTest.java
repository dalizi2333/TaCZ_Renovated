package com.tacz.guns.api.item.ammo;

import com.tacz.guns.api.item.IAmmo;
import javax.annotation.Nullable;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemStacksResourceHandler;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Ammo availability checks must simulate extraction without leaking or nesting-failing transactions. */
class AmmoSourceRegistryTest {
    private static final String TEST_AMMO_ID = "tacz:ammo_source_registry_test_ammo";
    private static TestAmmoItem ammoItem;

    @BeforeAll
    @SuppressWarnings("unchecked")
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // NeoForge unitTest 启动后内置注册表已冻结；临时解冻仅注册测试弹药物品并立即恢复冻结（保留标签绑定）。
        MappedRegistry<Item> itemRegistry = (MappedRegistry<Item>) BuiltInRegistries.ITEM;
        itemRegistry.unfreeze(false);
        try {
            ammoItem = Registry.register(itemRegistry, Identifier.parse(TEST_AMMO_ID), new TestAmmoItem());
        } finally {
            itemRegistry.freeze();
        }
        // Late registration outside normal bootstrap skips holder default-component binding; bind minimal defaults explicitly.
        ammoItem.builtInRegistryHolder().bindComponents(
                DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build());
    }

    @Test
    void hasAmmoDoesNotConsumeAmmoOrLeakRootTransaction() {
        ItemStacksResourceHandler handler = handlerWith(ammoStack(8));

        assertTrue(AmmoSourceRegistry.hasAmmo(handler, null, ItemStack.EMPTY));
        assertEquals(8, handler.getAmountAsInt(0), "hasAmmo must not consume loose ammo");
        assertEquals(Transaction.Lifecycle.NONE, Transaction.getLifecycle());

        // Simulates another mod (e.g. Powah) opening a root transaction right after an ammo check.
        try (Transaction tx = Transaction.openRoot()) {
            assertTrue(AmmoSourceRegistry.hasAmmo(handler, null, ItemStack.EMPTY));
            assertEquals(8, handler.getAmountAsInt(0));
            tx.commit();
        }
        assertEquals(Transaction.Lifecycle.NONE, Transaction.getLifecycle());
        assertEquals(8, handler.getAmountAsInt(0));

        // Repeated checks on the same thread keep succeeding.
        for (int i = 0; i < 20; i++) {
            assertTrue(AmmoSourceRegistry.hasAmmo(handler, null, ItemStack.EMPTY));
        }
        assertEquals(8, handler.getAmountAsInt(0));
        assertEquals(Transaction.Lifecycle.NONE, Transaction.getLifecycle());
    }

    @Test
    void hasAmmoOnSeparateThreadLeavesNoRootTransaction() throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                ItemStacksResourceHandler handler = handlerWith(ammoStack(3));
                for (int i = 0; i < 10; i++) {
                    assertTrue(AmmoSourceRegistry.hasAmmo(handler, null, ItemStack.EMPTY));
                    assertEquals(3, handler.getAmountAsInt(0));
                    assertEquals(Transaction.Lifecycle.NONE, Transaction.getLifecycle());
                }
                try (Transaction tx = Transaction.openRoot()) {
                    tx.commit();
                }
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "Render thread");
        thread.start();
        thread.join(10_000);

        assertFalse(thread.isAlive(), "Render thread check timed out");
        assertNull(failure.get(), () -> "Render thread check failed: " + failure.get());
    }

    @Test
    void hasAmmoInsideOuterTransactionUsesNestedRollback() {
        ItemStacksResourceHandler handler = handlerWith(ammoStack(10));

        // Outer transaction aborted: outer's own extraction is rolled back, probe didn't touch it.
        try (Transaction outer = Transaction.openRoot()) {
            assertEquals(2, handler.extract(0, handler.getResource(0), 2, outer));
            assertTrue(AmmoSourceRegistry.hasAmmo(handler, null, ItemStack.EMPTY));
            assertEquals(8, handler.getAmountAsInt(0));
            assertEquals(Transaction.Lifecycle.OPEN, Transaction.getLifecycle());
        }
        assertEquals(10, handler.getAmountAsInt(0));
        assertEquals(Transaction.Lifecycle.NONE, Transaction.getLifecycle());

        // Outer transaction committed: outer's own extraction commits, probe still consumed nothing extra.
        try (Transaction outer = Transaction.openRoot()) {
            assertEquals(2, handler.extract(0, handler.getResource(0), 2, outer));
            assertTrue(AmmoSourceRegistry.hasAmmo(handler, null, ItemStack.EMPTY));
            assertEquals(8, handler.getAmountAsInt(0));
            assertEquals(Transaction.Lifecycle.OPEN, Transaction.getLifecycle());
            outer.commit();
        }
        assertEquals(8, handler.getAmountAsInt(0));
        assertEquals(Transaction.Lifecycle.NONE, Transaction.getLifecycle());
    }

    @Test
    void readOnlySlotReturnsFalseWithoutLeakingTransaction() {
        ItemStacksResourceHandler readOnly = new ItemStacksResourceHandler(NonNullList.of(ItemStack.EMPTY, ammoStack(4))) {
            @Override
            public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
                return 0;
            }
        };

        assertFalse(AmmoSourceRegistry.hasAmmo(readOnly, null, ItemStack.EMPTY));
        assertEquals(4, readOnly.getAmountAsInt(0));
        assertEquals(Transaction.Lifecycle.NONE, Transaction.getLifecycle());
        try (Transaction tx = Transaction.openRoot()) {
            tx.commit();
        }
    }

    @Test
    void throwingExtractStillRollsBackAndClosesTransaction() {
        ItemStacksResourceHandler throwing = new ItemStacksResourceHandler(NonNullList.of(ItemStack.EMPTY, ammoStack(4))) {
            @Override
            public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
                super.extract(index, resource, amount, transaction);
                throw new IllegalStateException("boom");
            }
        };

        assertThrows(IllegalStateException.class,
                () -> AmmoSourceRegistry.hasAmmo(throwing, null, ItemStack.EMPTY));
        assertEquals(4, throwing.getAmountAsInt(0), "failed probe must roll back partial extraction");
        assertEquals(Transaction.Lifecycle.NONE, Transaction.getLifecycle());
        try (Transaction tx = Transaction.openRoot()) {
            tx.commit();
        }
    }

    @Test
    void repeatedProbesThenConsumeAmmoDebitsExactAmount() {
        ItemStacksResourceHandler handler = handlerWith(ammoStack(3));

        assertTrue(AmmoSourceRegistry.hasAmmo(handler, null, ItemStack.EMPTY));
        assertTrue(AmmoSourceRegistry.hasAmmo(handler, null, ItemStack.EMPTY));
        assertEquals(3, handler.getAmountAsInt(0), "repeated probes must not consume ammo");

        assertEquals(2, AmmoSourceRegistry.consumeAmmo(handler, null, ItemStack.EMPTY, 2));
        assertEquals(1, handler.getAmountAsInt(0), "consumeAmmo must debit the exact requested amount");
        assertEquals(Transaction.Lifecycle.NONE, Transaction.getLifecycle());
        assertTrue(AmmoSourceRegistry.hasAmmo(handler, null, ItemStack.EMPTY));
        assertEquals(1, handler.getAmountAsInt(0));
    }

    private static ItemStacksResourceHandler handlerWith(ItemStack... stacks) {
        return new ItemStacksResourceHandler(NonNullList.of(ItemStack.EMPTY, stacks));
    }

    private static ItemStack ammoStack(int count) {
        ItemStack stack = new ItemStack(ammoItem, count);
        // Non-empty component patch lets ItemResource.of(stack) wrap the stack directly without a registry lookup.
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("tacz-test-ammo"));
        return stack;
    }

    private static final class TestAmmoItem extends Item implements IAmmo {
        TestAmmoItem() {
            super(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, Identifier.parse(TEST_AMMO_ID))));
        }

        @Override
        public Identifier getAmmoId(ItemStack ammo) {
            return Identifier.parse(TEST_AMMO_ID);
        }

        @Override
        public void setAmmoId(ItemStack ammo, @Nullable Identifier ammoId) {
        }

        @Override
        public boolean isAmmoOfGun(ItemStack gun, ItemStack ammo) {
            return true;
        }
    }
}
