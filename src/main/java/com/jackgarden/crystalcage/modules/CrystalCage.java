package com.jackgarden.crystalcage.modules;

import com.jackgarden.crystalcage.CrystalCageAddon;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class CrystalCage extends Module {
    private final SettingGroup sgGeneral = this.settings.getDefaultGroup();
    private final SettingGroup sgStructure = this.settings.createGroup("Structure");
    private final SettingGroup sgAdvanced = this.settings.createGroup("Advanced");
    private final SettingGroup sgRender = this.settings.createGroup("Render");

    private final Setting<Keybind> buildKey = this.sgGeneral.add(
        new KeybindSetting.Builder()
            .name("build-key")
            .description("Press to build the obsidian cage and place end crystals around it.")
            .defaultValue(Keybind.fromKey(71))
            .action(this::build)
            .build()
    );
    private final Setting<Keybind> clearKey = this.sgGeneral.add(
        new KeybindSetting.Builder()
            .name("clear-key")
            .description("Press to break the crystals and obsidian from the last build.")
            .defaultValue(Keybind.fromKey(88))
            .action(this::clear)
            .build()
    );
    private final Setting<Boolean> autoClear = this.sgGeneral.add(
        new BoolSetting.Builder()
            .name("auto-clear")
            .description("Clear the previous structure before building a new one.")
            .defaultValue(true)
            .build()
    );
    private final Setting<Boolean> onlyInAir = this.sgGeneral.add(
        new BoolSetting.Builder()
            .name("only-in-air")
            .description("Only trigger when you are not standing on the ground.")
            .defaultValue(false)
            .build()
    );
    private final Setting<Integer> radius = this.sgStructure.add(
        new IntSetting.Builder()
            .name("radius")
            .description("Radius of the obsidian cage (1 = 3x3, 2 = 5x5).")
            .defaultValue(1)
            .range(1, 3)
            .sliderRange(1, 3)
            .build()
    );
    private final Setting<Integer> height = this.sgStructure.add(
        new IntSetting.Builder()
            .name("height")
            .description("Wall height above your feet.")
            .defaultValue(2)
            .range(1, 5)
            .sliderRange(1, 5)
            .build()
    );
    private final Setting<Boolean> floor = this.sgStructure.add(
        new BoolSetting.Builder()
            .name("floor")
            .description("Place an obsidian floor beneath you so you do not fall.")
            .defaultValue(true)
            .build()
    );
    private final Setting<Boolean> roof = this.sgStructure.add(
        new BoolSetting.Builder()
            .name("roof")
            .description("Close the top of the cage.")
            .defaultValue(false)
            .build()
    );
    private final Setting<CrystalLayout> crystalLayout = this.sgStructure.add(
        new EnumSetting.Builder<CrystalLayout>()
            .name("crystal-layout")
            .description("Where to place end crystals on the surrounding obsidian.")
            .defaultValue(CrystalLayout.Corners4)
            .build()
    );
    private final Setting<Integer> crystals = this.sgStructure.add(
        new IntSetting.Builder()
            .name("max-crystals")
            .description("Maximum number of end crystals to place in one build.")
            .defaultValue(4)
            .range(1, 16)
            .sliderRange(1, 16)
            .build()
    );
    private final Setting<Integer> perTick = this.sgAdvanced.add(
        new IntSetting.Builder()
            .name("blocks-per-tick")
            .description("How many blocks/crystals to place each tick. Higher is faster.")
            .defaultValue(4)
            .range(1, 36)
            .sliderRange(1, 36)
            .build()
    );
    private final Setting<Boolean> rotate = this.sgAdvanced.add(
        new BoolSetting.Builder()
            .name("rotate")
            .description("Rotate your camera toward each placement (off = silent fast placement).")
            .defaultValue(false)
            .build()
    );
    private final Setting<Boolean> swingHand = this.sgAdvanced.add(
        new BoolSetting.Builder()
            .name("swing-hand")
            .description("Swing your hand visually when placing.")
            .defaultValue(true)
            .build()
    );
    private final Setting<Boolean> showPreview = this.sgRender.add(
        new BoolSetting.Builder()
            .name("show-preview")
            .description("Highlight the cage and crystal positions before building.")
            .defaultValue(true)
            .build()
    );
    private final Setting<SettingColor> cageColor = this.sgRender.add(
        new ColorSetting.Builder()
            .name("cage-color")
            .description("Preview color for obsidian.")
            .defaultValue(new SettingColor(120, 60, 220, 90))
            .build()
    );

    private final List<Task> queue = new ArrayList<>();
    private final List<BlockPos> placedObsidian = new ArrayList<>();
    private final List<BlockPos> crystalBases = new ArrayList<>();
    private final List<BlockPos> preview = new ArrayList<>();

    public CrystalCage() {
        super(CrystalCageAddon.CATEGORY, "crystal-cage", "One-click airborne obsidian cage with end crystals placed around it.");
    }

    @Override
    public void onDeactivate() {
        this.queue.clear();
        this.placedObsidian.clear();
        this.crystalBases.clear();
        this.preview.clear();
    }

    private void build() {
        if (this.mc.player == null || this.mc.level == null) {
            return;
        }

        if (this.onlyInAir.get() && this.mc.player.onGround()) {
            this.warning("You must be in the air to build.");
            return;
        }

        int r = this.radius.get();
        int h = this.height.get();
        BlockPos c = this.mc.player.blockPosition();
        int baseY = c.getY() - 1;
        Set<BlockPos> obsidianPositions = new LinkedHashSet<>();
        Set<BlockPos> crystalPositions = new LinkedHashSet<>();

        if (this.floor.get()) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    obsidianPositions.add(new BlockPos(c.getX() + dx, baseY, c.getZ() + dz));
                }
            }
        }

        for (int y = c.getY(); y < c.getY() + h; y++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) == r || Math.abs(dz) == r) {
                        obsidianPositions.add(new BlockPos(c.getX() + dx, y, c.getZ() + dz));
                    }
                }
            }
        }

        if (this.roof.get()) {
            int roofY = c.getY() + h;

            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    obsidianPositions.add(new BlockPos(c.getX() + dx, roofY, c.getZ() + dz));
                }
            }
        }

        CrystalLayout layout = this.crystalLayout.get();
        if (layout != CrystalLayout.None) {
            int crystalBaseY = this.floor.get() ? baseY : c.getY();
            List<BlockPos> bases = new ArrayList<>();

            if (layout == CrystalLayout.Corners4) {
                bases.add(new BlockPos(c.getX() + r + 1, crystalBaseY, c.getZ()));
                bases.add(new BlockPos(c.getX() - r - 1, crystalBaseY, c.getZ()));
                bases.add(new BlockPos(c.getX(), crystalBaseY, c.getZ() + r + 1));
                bases.add(new BlockPos(c.getX(), crystalBaseY, c.getZ() - r - 1));
            } else if (layout == CrystalLayout.Ring8) {
                int outer = r + 1;

                for (int dx = -outer; dx <= outer; dx++) {
                    for (int dz = -outer; dz <= outer; dz++) {
                        if (Math.abs(dx) == outer || Math.abs(dz) == outer) {
                            bases.add(new BlockPos(c.getX() + dx, crystalBaseY, c.getZ() + dz));
                        }
                    }
                }
            } else if (layout == CrystalLayout.Top4) {
                int topY = c.getY() + h;
                bases.add(new BlockPos(c.getX() + r, topY, c.getZ()));
                bases.add(new BlockPos(c.getX() - r, topY, c.getZ()));
                bases.add(new BlockPos(c.getX(), topY, c.getZ() + r));
                bases.add(new BlockPos(c.getX(), topY, c.getZ() - r));
                obsidianPositions.add(new BlockPos(c.getX() + r, topY - 1, c.getZ()));
                obsidianPositions.add(new BlockPos(c.getX() - r, topY - 1, c.getZ()));
                obsidianPositions.add(new BlockPos(c.getX(), topY - 1, c.getZ() + r));
                obsidianPositions.add(new BlockPos(c.getX(), topY - 1, c.getZ() - r));
            }

            int max = this.crystals.get();

            for (BlockPos base : bases) {
                if (crystalPositions.size() >= max) {
                    break;
                }

                obsidianPositions.add(base);
                crystalPositions.add(base.above());
            }
        }

        obsidianPositions.removeIf(pos -> !this.mc.level.getBlockState(pos).isAir());
        crystalPositions.removeIf(pos -> !this.mc.level.getBlockState(pos).isAir());
        int needObsidian = obsidianPositions.size();
        int needCrystals = crystalPositions.size();
        FindItemResult obs = InvUtils.find(Items.OBSIDIAN);
        FindItemResult cry = InvUtils.find(Items.END_CRYSTAL);

        if (obs.count() < needObsidian) {
            this.error("Not enough obsidian: need %d, have %d.", needObsidian, obs.count());
        } else if (cry.count() < needCrystals) {
            this.error("Not enough end crystals: need %d, have %d.", needCrystals, cry.count());
        } else {
            if (this.autoClear.get() && (!this.placedObsidian.isEmpty() || !this.crystalBases.isEmpty())) {
                this.clear();
            }

            this.queue.clear();
            this.placedObsidian.clear();
            this.crystalBases.clear();
            this.preview.clear();
            List<BlockPos> sortedObsidian = new ArrayList<>();
            Set<BlockPos> remaining = new HashSet<>(obsidianPositions);
            Set<BlockPos> placed = new HashSet<>();

            while (!remaining.isEmpty()) {
                BlockPos best = null;
                double bestScore = Double.MAX_VALUE;

                for (BlockPos pos : remaining) {
                    if (this.hasSolidNeighbor(pos, placed)) {
                        double score = (double) (Math.abs(pos.getX() - c.getX()) + Math.abs(pos.getZ() - c.getZ()))
                            + (double) (pos.getY() - baseY) * 0.1;

                        if (score < bestScore) {
                            bestScore = score;
                            best = pos;
                        }
                    }
                }

                if (best == null) {
                    sortedObsidian.addAll(remaining);
                    break;
                }

                sortedObsidian.add(best);
                placed.add(best);
                remaining.remove(best);
            }

            for (BlockPos pos : sortedObsidian) {
                this.queue.add(new Task(pos, false, 0));
            }

            for (BlockPos pos : crystalPositions) {
                this.queue.add(new Task(pos, true, 0));
            }

            this.crystalBases.addAll(crystalPositions);
            this.preview.addAll(sortedObsidian);
            this.preview.addAll(crystalPositions);
            this.info("Building cage: %d obsidian, %d crystals.", needObsidian, needCrystals);
        }
    }

    private boolean hasSolidNeighbor(BlockPos pos, Set<BlockPos> placed) {
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = pos.relative(direction);

            if (placed.contains(neighbor)) {
                return true;
            }

            if (!this.mc.level.getBlockState(neighbor).isAir()) {
                return true;
            }
        }

        return false;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (this.queue.isEmpty()) {
            return;
        }

        if (this.mc.player != null && this.mc.level != null) {
            int limit = Math.min(this.perTick.get(), this.queue.size());
            List<Task> retry = new ArrayList<>();

            for (int i = 0; i < limit; i++) {
                Task task = this.queue.remove(0);
                boolean ok;

                if (task.crystal()) {
                    ok = this.placeCrystal(task.pos());
                } else {
                    ok = this.placeObsidian(task.pos());
                }

                if (!ok && task.retries() < 4) {
                    retry.add(new Task(task.pos(), task.crystal(), task.retries() + 1));
                } else {
                    this.preview.remove(task.pos());

                    if (!ok && task.crystal()) {
                        this.crystalBases.remove(task.pos());
                    }

                    if (ok && !task.crystal()) {
                        this.placedObsidian.add(task.pos());
                    }
                }
            }

            this.queue.addAll(0, retry);
        } else {
            this.queue.clear();
        }
    }

    private boolean placeObsidian(BlockPos pos) {
        if (!this.mc.level.getBlockState(pos).isAir()) {
            return true;
        }

        if (!BlockUtils.canPlaceBlock(pos, false, Blocks.OBSIDIAN)) {
            return false;
        }

        int slot = this.ensureHotbar(Items.OBSIDIAN, 0);

        if (slot < 0) {
            return false;
        }

        FindItemResult fir = new FindItemResult(slot, this.mc.player.getInventory().getItem(slot).getCount());
        return BlockUtils.place(pos, fir, this.rotate.get(), 100, this.swingHand.get(), false, false);
    }

    private boolean placeCrystal(BlockPos pos) {
        BlockPos base = pos.below();

        if (!this.mc.level.getBlockState(base).is(Blocks.OBSIDIAN)
            && !this.mc.level.getBlockState(base).is(Blocks.BEDROCK)) {
            return false;
        }

        if (!this.mc.level.getBlockState(pos).isAir()) {
            return true;
        }

        int slot = this.ensureHotbar(Items.END_CRYSTAL, 1);

        if (slot < 0) {
            return false;
        }

        InvUtils.swap(slot, false);
        Vec3 hitPos = Vec3.atCenterOf(base).add(0.0, 0.5, 0.0);
        BlockHitResult hit = new BlockHitResult(hitPos, Direction.UP, base, false);
        BlockUtils.interact(hit, InteractionHand.MAIN_HAND, this.swingHand.get());
        return true;
    }

    private int ensureHotbar(Item item, int preferredSlot) {
        FindItemResult hotbar = InvUtils.findInHotbar(item);

        if (hotbar.found() && hotbar.isHotbar() && hotbar.slot() >= 0 && hotbar.slot() <= 8) {
            return hotbar.slot();
        }

        FindItemResult any = InvUtils.find(item);

        if (any.found() && any.isMain()) {
            int target = preferredSlot;

            for (int i = 0; i < 9; i++) {
                if (this.mc.player.getInventory().getItem(i).isEmpty()) {
                    target = i;
                    break;
                }
            }

            InvUtils.move().from(any.slot()).toHotbar(target);
            return target;
        }

        return -1;
    }

    private void clear() {
        this.queue.clear();
        this.preview.clear();

        if (this.mc.player != null && this.mc.level != null) {
            for (BlockPos crystalPos : this.crystalBases) {
                for (EndCrystal entity : this.mc.level.getEntitiesOfClass(
                    EndCrystal.class, new AABB(crystalPos).inflate(0.5), e -> true
                )) {
                    this.mc.gameMode.attack(this.mc.player, entity);
                }
            }

            for (BlockPos pos : this.placedObsidian) {
                if (this.mc.level.getBlockState(pos).is(Blocks.OBSIDIAN)) {
                    BlockUtils.breakBlock(pos, this.swingHand.get());
                }
            }

            this.placedObsidian.clear();
            this.crystalBases.clear();
            this.info("Cleared previous structure.");
        }
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (this.showPreview.get() && !this.preview.isEmpty() && this.mc.level != null) {
            Set<BlockPos> crystalSet = new HashSet<>(this.crystalBases);

            for (BlockPos pos : this.preview) {
                Color color = crystalSet.contains(pos) ? new Color(255, 120, 40, 110) : this.cageColor.get();
                event.renderer.box(new AABB(pos), color, color, ShapeMode.Sides, 0);
            }
        }
    }

    public enum CrystalLayout {
        Corners4,
        Ring8,
        Top4,
        None
    }

    private record Task(BlockPos pos, boolean crystal, int retries) {
    }
}
