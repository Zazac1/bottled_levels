package fr.zazac1.bottledlevels;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Forge implementation of the reusable, whole-level experience bottle. */
public class XpBottleItem extends Item {
    private static final String NBT_FORMAT = "BottledLevelsFormat";
    private static final int FORMAT_WHOLE_LEVELS = 2;
    private static final String NBT_STORED_LEVELS = "StoredLevels";
    private static final String LEGACY_STORED_XP = "StoredXP";
    private static final String LEGACY_STORED_LEVELS = "LevelsAbsorbed";
    private static final int DRINK_SOUND_INTERVAL_TICKS = 4;
    private static final int DRINK_SOUND_START_DELAY_TICKS = 7;

    public XpBottleItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(this)) {
            if (!level.isClientSide()) player.displayClientMessage(new TranslatableComponent("item.bottled_levels.xp_bottle.cooldown"), true);
            return InteractionResultHolder.fail(stack);
        }
        if (player.isShiftKeyDown()) {
            if (level.isClientSide()) return InteractionResultHolder.sidedSuccess(stack, true);
            return result(transfer(level, player, hand, true), stack);
        }

        if (readContents(stack).levels() == 0) return InteractionResultHolder.pass(stack);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    private InteractionResultHolder<ItemStack> result(InteractionResult result, ItemStack stack) {
        if (result == InteractionResult.FAIL) return InteractionResultHolder.fail(stack);
        if (result == InteractionResult.PASS) return InteractionResultHolder.pass(stack);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.DRINK;
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return 32;
    }

    @Override
    public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remainingUseTicks) {
        int elapsedUseTicks = getUseDuration(stack) - remainingUseTicks;
        if (!level.isClientSide()
                && elapsedUseTicks > DRINK_SOUND_START_DELAY_TICKS
                && remainingUseTicks % DRINK_SOUND_INTERVAL_TICKS == 0) {
            level.playSound(null, user.getX(), user.getY(), user.getZ(),
                    SoundEvents.GENERIC_DRINK, SoundSource.PLAYERS, 0.5f, 0.9f);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity user) {
        if (!level.isClientSide() && user instanceof Player player) {
            transfer(level, player, player.getUsedItemHand(), false);
        }
        return playerStack(user, stack);
    }

    private ItemStack playerStack(LivingEntity user, ItemStack fallback) {
        return user instanceof Player player ? player.getItemInHand(player.getUsedItemHand()) : fallback;
    }

    private InteractionResult transfer(Level level, Player player, InteractionHand hand, boolean depositing) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(this)) {
            player.displayClientMessage(new TranslatableComponent("item.bottled_levels.xp_bottle.cooldown"), true);
            return InteractionResult.FAIL;
        }

        BottleContents contents = readContents(stack);
        if (contents.ambiguousLegacy()) {
            player.displayClientMessage(new TranslatableComponent("item.bottled_levels.xp_bottle.legacy_ambiguous"), true);
            return InteractionResult.FAIL;
        }

        WorldBottleConfig config = WorldBottleConfig.get(level.getServer());
        LevelTransferService.Transfer transfer = depositing
                ? LevelTransferService.deposit(player.experienceLevel, contents.levels(), config.maxLevels)
                : LevelTransferService.withdraw(player.experienceLevel, contents.levels());
        if (!transfer.valid()) return InteractionResult.FAIL;
        if (!transfer.changed()) return InteractionResult.CONSUME;

        if (!applyToOneBottle(player, stack, transfer.storedLevelsAfter(), config.maxLevels)) {
            player.displayClientMessage(new TranslatableComponent("item.bottled_levels.xp_bottle.inventory_full"), true);
            return InteractionResult.FAIL;
        }

        float progress = player.experienceProgress;
        player.giveExperienceLevels(transfer.playerLevelsAfter() - player.experienceLevel);
        player.experienceProgress = progress;
        if (config.cooldownSeconds > 0) player.getCooldowns().addCooldown(this, config.cooldownSeconds * 20);
        if (depositing && config.damageOnDeposit && config.depositDamage > 0.0f) {
            player.hurt(DamageSource.GENERIC, config.depositDamage);
        }
        playTransferSound(level, player, depositing, transfer.storedLevelsAfter(), config.maxLevels);
        return InteractionResult.CONSUME;
    }

    private boolean applyToOneBottle(Player player, ItemStack stack, int storedLevels, int capacity) {
        if (stack.getCount() == 1) {
            writeContents(stack, storedLevels, capacity);
            return true;
        }

        ItemStack changedBottle = stack.copy();
        changedBottle.setCount(1);
        writeContents(changedBottle, storedLevels, capacity);
        if (!canStoreChangedBottle(player, stack, changedBottle)) return false;

        stack.shrink(1);
        if (player.getInventory().add(changedBottle)) return true;
        stack.grow(1);
        return false;
    }

    private boolean canStoreChangedBottle(Player player, ItemStack original, ItemStack changedBottle) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack candidate = player.getInventory().getItem(slot);
            if (candidate == original) continue;
            if (candidate.isEmpty()) return true;
            if (ItemStack.isSameItemSameTags(candidate, changedBottle)
                    && candidate.getCount() <= candidate.getMaxStackSize() - changedBottle.getCount()) return true;
        }
        return false;
    }

    private void playTransferSound(Level level, Player player, boolean depositing, int storedAfter, int capacity) {
        if (depositing) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    storedAfter >= capacity ? SoundEvents.PLAYER_LEVELUP : SoundEvents.EXPERIENCE_ORB_PICKUP,
                    SoundSource.PLAYERS, 0.5f, 1.0f);
        } else {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.BOTTLE_EMPTY, SoundSource.PLAYERS, 0.8f, 1.0f);
        }
    }

    private BottleContents readContents(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null) return BottleContents.empty();
        if (getInt(tag, NBT_FORMAT, 0) >= FORMAT_WHOLE_LEVELS) {
            int levels = getInt(tag, NBT_STORED_LEVELS, -1);
            return levels >= 0 ? new BottleContents(levels, false) : BottleContents.ambiguous();
        }
        if (tag.contains(LEGACY_STORED_LEVELS, Tag.TAG_ANY_NUMERIC)) {
            int legacyLevels = getInt(tag, LEGACY_STORED_LEVELS, -1);
            return legacyLevels >= 0 ? new BottleContents(legacyLevels, false) : BottleContents.ambiguous();
        }
        return getInt(tag, LEGACY_STORED_XP, 0) > 0 ? BottleContents.ambiguous() : BottleContents.empty();
    }

    private int getInt(CompoundTag tag, String key, int fallback) {
        return tag.contains(key, Tag.TAG_ANY_NUMERIC) ? tag.getInt(key) : fallback;
    }

    private void writeContents(ItemStack stack, int levels, int capacity) {
        if (levels == 0) {
            clearContents(stack);
            return;
        }
        CompoundTag tag = stack.getOrCreateTag();
        tag.putInt(NBT_FORMAT, FORMAT_WHOLE_LEVELS);
        tag.putInt(NBT_STORED_LEVELS, levels);
        int tier = Math.min(9, (int) (((long) levels * 9 + capacity - 1) / capacity));
        tag.putInt("CustomModelData", tier);
    }

    private void clearContents(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null) return;
        tag.remove(NBT_FORMAT);
        tag.remove(NBT_STORED_LEVELS);
        tag.remove(LEGACY_STORED_XP);
        tag.remove(LEGACY_STORED_LEVELS);
        tag.remove("CustomModelData");
        if (tag.isEmpty()) stack.setTag(null);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        BottleContents contents = readContents(stack);
        if (contents.ambiguousLegacy()) {
            tooltip.add(new TranslatableComponent("item.bottled_levels.xp_bottle.legacy_ambiguous").withStyle(ChatFormatting.RED));
            return;
        }
        tooltip.add(new TranslatableComponent("item.bottled_levels.xp_bottle.levels", contents.levels()).withStyle(ChatFormatting.GREEN));
    }

    private record BottleContents(int levels, boolean ambiguousLegacy) {
        static BottleContents empty() { return new BottleContents(0, false); }
        static BottleContents ambiguous() { return new BottleContents(0, true); }
    }
}
