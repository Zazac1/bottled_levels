package fr.zazac1.bottledlevels;

import net.minecraft.util.text.TextFormatting;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TranslationTextComponent;
import net.minecraft.util.SoundEvents;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.Hand;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.ActionResult;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.UseAction;
import net.minecraft.world.World;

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
    public ActionResult<ItemStack> use(World level, PlayerEntity player, Hand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(this)) {
            if (!level.isClientSide()) player.displayClientMessage(new TranslationTextComponent("item.bottled_levels.xp_bottle.cooldown"), true);
            return ActionResult.fail(stack);
        }
        if (player.isShiftKeyDown()) {
            if (level.isClientSide()) return ActionResult.sidedSuccess(stack, true);
            return result(transfer(level, player, hand, true), stack);
        }

        if (readContents(stack).levels() == 0) return ActionResult.pass(stack);
        player.startUsingItem(hand);
        return ActionResult.consume(stack);
    }

    private ActionResult<ItemStack> result(ActionResultType result, ItemStack stack) {
        if (result == ActionResultType.FAIL) return ActionResult.fail(stack);
        if (result == ActionResultType.PASS) return ActionResult.pass(stack);
        return ActionResult.consume(stack);
    }

    @Override
    public UseAction getUseAnimation(ItemStack stack) {
        return UseAction.DRINK;
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return 32;
    }

    @Override
    public void onUseTick(World level, LivingEntity user, ItemStack stack, int remainingUseTicks) {
        int elapsedUseTicks = getUseDuration(stack) - remainingUseTicks;
        if (!level.isClientSide()
                && elapsedUseTicks > DRINK_SOUND_START_DELAY_TICKS
                && remainingUseTicks % DRINK_SOUND_INTERVAL_TICKS == 0) {
            level.playSound(null, user.getX(), user.getY(), user.getZ(),
                    SoundEvents.GENERIC_DRINK, SoundCategory.PLAYERS, 0.5f, 0.9f);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, World level, LivingEntity user) {
        if (!level.isClientSide() && user instanceof PlayerEntity) {
            PlayerEntity player = (PlayerEntity) user;
            transfer(level, player, player.getUsedItemHand(), false);
        }
        return playerStack(user, stack);
    }

    private ItemStack playerStack(LivingEntity user, ItemStack fallback) {
        if (user instanceof PlayerEntity) {
            PlayerEntity player = (PlayerEntity) user;
            return player.getItemInHand(player.getUsedItemHand());
        }
        return fallback;
    }

    private ActionResultType transfer(World level, PlayerEntity player, Hand hand, boolean depositing) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(this)) {
            player.displayClientMessage(new TranslationTextComponent("item.bottled_levels.xp_bottle.cooldown"), true);
            return ActionResultType.FAIL;
        }

        BottleContents contents = readContents(stack);
        if (contents.ambiguousLegacy()) {
            player.displayClientMessage(new TranslationTextComponent("item.bottled_levels.xp_bottle.legacy_ambiguous"), true);
            return ActionResultType.FAIL;
        }

        WorldBottleConfig config = WorldBottleConfig.get(level.getServer());
        LevelTransferService.Transfer transfer = depositing
                ? LevelTransferService.deposit(player.experienceLevel, contents.levels(), config.maxLevels)
                : LevelTransferService.withdraw(player.experienceLevel, contents.levels());
        if (!transfer.valid()) return ActionResultType.FAIL;
        if (!transfer.changed()) return ActionResultType.CONSUME;

        if (!applyToOneBottle(player, stack, transfer.storedLevelsAfter(), config.maxLevels)) {
            player.displayClientMessage(new TranslationTextComponent("item.bottled_levels.xp_bottle.inventory_full"), true);
            return ActionResultType.FAIL;
        }

        float progress = player.experienceProgress;
        player.giveExperienceLevels(transfer.playerLevelsAfter() - player.experienceLevel);
        player.experienceProgress = progress;
        if (config.cooldownSeconds > 0) player.getCooldowns().addCooldown(this, config.cooldownSeconds * 20);
        if (depositing && config.damageOnDeposit && config.depositDamage > 0.0f) {
            player.hurt(DamageSource.GENERIC, config.depositDamage);
        }
        playTransferSound(level, player, depositing, transfer.storedLevelsAfter(), config.maxLevels);
        return ActionResultType.CONSUME;
    }

    private boolean applyToOneBottle(PlayerEntity player, ItemStack stack, int storedLevels, int capacity) {
        if (stack.getCount() == 1) {
            writeContents(stack, storedLevels, capacity);
            return true;
        }

        ItemStack changedBottle = stack.copy();
        changedBottle.setCount(1);
        writeContents(changedBottle, storedLevels, capacity);
        if (!canStoreChangedBottle(player, stack, changedBottle)) return false;

        stack.shrink(1);
        if (player.inventory.add(changedBottle)) return true;
        stack.grow(1);
        return false;
    }

    private boolean canStoreChangedBottle(PlayerEntity player, ItemStack original, ItemStack changedBottle) {
        for (int slot = 0; slot < player.inventory.getContainerSize(); slot++) {
            ItemStack candidate = player.inventory.getItem(slot);
            if (candidate == original) continue;
            if (candidate.isEmpty()) return true;
            if (ItemStack.isSame(candidate, changedBottle) && ItemStack.tagMatches(candidate, changedBottle)
                    && candidate.getCount() <= candidate.getMaxStackSize() - changedBottle.getCount()) return true;
        }
        return false;
    }

    private void playTransferSound(World level, PlayerEntity player, boolean depositing, int storedAfter, int capacity) {
        if (depositing) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    storedAfter >= capacity ? SoundEvents.PLAYER_LEVELUP : SoundEvents.EXPERIENCE_ORB_PICKUP,
                    SoundCategory.PLAYERS, 0.5f, 1.0f);
        } else {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.BOTTLE_EMPTY, SoundCategory.PLAYERS, 0.8f, 1.0f);
        }
    }

    private BottleContents readContents(ItemStack stack) {
        CompoundNBT tag = stack.getTag();
        if (tag == null) return BottleContents.empty();
        if (getInt(tag, NBT_FORMAT, 0) >= FORMAT_WHOLE_LEVELS) {
            int levels = getInt(tag, NBT_STORED_LEVELS, -1);
            return levels >= 0 ? new BottleContents(levels, false) : BottleContents.ambiguous();
        }
        if (tag.contains(LEGACY_STORED_LEVELS, 99)) {
            int legacyLevels = getInt(tag, LEGACY_STORED_LEVELS, -1);
            return legacyLevels >= 0 ? new BottleContents(legacyLevels, false) : BottleContents.ambiguous();
        }
        return getInt(tag, LEGACY_STORED_XP, 0) > 0 ? BottleContents.ambiguous() : BottleContents.empty();
    }

    private int getInt(CompoundNBT tag, String key, int fallback) {
        return tag.contains(key, 99) ? tag.getInt(key) : fallback;
    }

    private void writeContents(ItemStack stack, int levels, int capacity) {
        if (levels == 0) {
            clearContents(stack);
            return;
        }
        CompoundNBT tag = stack.getOrCreateTag();
        tag.putInt(NBT_FORMAT, FORMAT_WHOLE_LEVELS);
        tag.putInt(NBT_STORED_LEVELS, levels);
        int tier = Math.min(9, (int) (((long) levels * 9 + capacity - 1) / capacity));
        tag.putInt("CustomModelData", tier);
    }

    private void clearContents(ItemStack stack) {
        CompoundNBT tag = stack.getTag();
        if (tag == null) return;
        tag.remove(NBT_FORMAT);
        tag.remove(NBT_STORED_LEVELS);
        tag.remove(LEGACY_STORED_XP);
        tag.remove(LEGACY_STORED_LEVELS);
        tag.remove("CustomModelData");
        if (tag.isEmpty()) stack.setTag(null);
    }

    @Override
    public void appendHoverText(ItemStack stack, World level, List<ITextComponent> tooltip, ITooltipFlag flag) {
        BottleContents contents = readContents(stack);
        if (contents.ambiguousLegacy()) {
            tooltip.add(new TranslationTextComponent("item.bottled_levels.xp_bottle.legacy_ambiguous").withStyle(TextFormatting.RED));
            return;
        }
        tooltip.add(new TranslationTextComponent("item.bottled_levels.xp_bottle.levels", contents.levels()).withStyle(TextFormatting.GREEN));
    }

    private static final class BottleContents {
        private final int levels;
        private final boolean ambiguousLegacy;

        private BottleContents(int levels, boolean ambiguousLegacy) {
            this.levels = levels;
            this.ambiguousLegacy = ambiguousLegacy;
        }

        int levels() { return levels; }
        boolean ambiguousLegacy() { return ambiguousLegacy; }
        static BottleContents empty() { return new BottleContents(0, false); }
        static BottleContents ambiguous() { return new BottleContents(0, true); }
    }
}
