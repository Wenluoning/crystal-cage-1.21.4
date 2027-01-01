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
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class CrystalCage extends Module {
    private final SettingGroup sgGeneral = this.settings.getDefaultGroup();
    private final SettingGroup sgStructure = this.settings.createGroup("结构");
    private final SettingGroup sgAdvanced = this.settings.createGroup("高级");
    private final SettingGroup sgRender = this.settings.createGroup("渲染");

    private final Setting<Keybind> buildKey = this.sgGeneral.add(
        new KeybindSetting.Builder()
            .name("建造按键")
            .description("按下后开始建造黑曜石笼子并放置末影水晶。")
            .defaultValue(Keybind.fromKey(71))
            .action(this::build)
            .build()
    );
    private final Setting<Keybind> clearKey = this.sgGeneral.add(
        new KeybindSetting.Builder()
            .name("清除按键")
            .description("按下后拆除上一次建造的水晶和黑曜石。")
            .defaultValue(Keybind.fromKey(88))
            .action(this::clear)
            .build()
    );
    private final Setting<Boolean> autoClear = this.sgGeneral.add(
        new BoolSetting.Builder()
            .name("自动清除")
            .description("建造新结构前先清除上一次的结构。")
            .defaultValue(true)
            .build()
    );
    private final Setting<Boolean> onlyInAir = this.sgGeneral.add(
        new BoolSetting.Builder()
            .name("仅空中触发")
            .description("只有你不站在地面时才触发。")
            .defaultValue(false)
            .build()
    );
    private final Setting<Integer> radius = this.sgStructure.add(
        new IntSetting.Builder()
            .name("半径")
            .description("黑曜石笼子的半径（1 = 3x3，2 = 5x5）。")
            .defaultValue(1)
            .range(1, 3)
            .sliderRange(1, 3)
            .build()
    );
    private final Setting<Integer> height = this.sgStructure.add(
        new IntSetting.Builder()
            .name("高度")
            .description("脚下往上墙的高度。")
            .defaultValue(2)
            .range(1, 5)
            .sliderRange(1, 5)
            .build()
    );
    private final Setting<Boolean> floor = this.sgStructure.add(
        new BoolSetting.Builder()
            .name("地板")
            .description("在脚下一层铺黑曜石地板，防止掉落。")
            .defaultValue(true)
            .build()
    );
    private final Setting<Boolean> roof = this.sgStructure.add(
        new BoolSetting.Builder()
            .name("顶盖")
            .description("封住笼子顶部。")
            .defaultValue(false)
            .build()
    );
    private final Setting<CrystalLayout> crystalLayout = this.sgStructure.add(
        new EnumSetting.Builder<CrystalLayout>()
            .name("水晶布局")
            .description("末影水晶放在周围黑曜石上的位置。")
            .defaultValue(CrystalLayout.Corners4)
            .build()
    );
    private final Setting<Integer> crystals = this.sgStructure.add(
        new IntSetting.Builder()
            .name("最大水晶数")
            .description("一次建造最多放置的末影水晶数量。")
            .defaultValue(4)
            .range(1, 16)
            .sliderRange(1, 16)
            .build()
    );
    private final Setting<Integer> perTick = this.sgAdvanced.add(
        new IntSetting.Builder()
            .name("每刻方块数")
            .description("每刻放置的方块/水晶数量，越大越快。")
            .defaultValue(4)
            .range(1, 36)
            .sliderRange(1, 36)
            .build()
    );
    private final Setting<Boolean> rotate = this.sgAdvanced.add(
        new BoolSetting.Builder()
            .name("旋转视角")
            .description("放置时镜头转向每个放置位置（关闭 = 静默快速放置）。")
            .defaultValue(false)
            .build()
    );
    private final Setting<Boolean> swingHand = this.sgAdvanced.add(
        new BoolSetting.Builder()
            .name("挥手")
            .description("放置时挥动手臂。")
            .defaultValue(true)
            .build()
    );
    private final Setting<Boolean> showPreview = this.sgRender.add(
        new BoolSetting.Builder()
            .name("显示预览")
            .description("建造前高亮显示笼子和水晶位置。")
            .defaultValue(true)
            .build()
    );
    private final Setting<SettingColor> cageColor = this.sgRender.add(
        new ColorSetting.Builder()
            .name("笼子颜色")
            .description("黑曜石预览颜色。")
            .defaultValue(new SettingColor(120, 60, 220, 90))
            .build()
    );

    private final List<Task> queue = new ArrayList<>();
    private final List<BlockPos> placedObsidian = new ArrayList<>();
    private final List<BlockPos> crystalBases = new ArrayList<>();
    private final List<BlockPos> preview = new ArrayList<>();

    public CrystalCage() {
        super(CrystalCageAddon.CATEGORY, "crystal-cage", "一键在空中搭建黑曜石笼子并在周围放置末影水晶。");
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
            this.warning("你必须在空中才能建造。");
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

        obsidianPositions.removeIf(pos -> !this.isFree(this.mc.level.getBlockState(pos)));
        crystalPositions.removeIf(pos -> !this.isFree(this.mc.level.getBlockState(pos)));
        int needObsidian = obsidianPositions.size();
        int needCrystals = crystalPositions.size();
        FindItemResult obs = InvUtils.find(Items.OBSIDIAN);
        FindItemResult cry = InvUtils.find(Items.END_CRYSTAL);

        if (obs.count() < needObsidian) {
            this.error("黑曜石不够：需要 %d 个，只有 %d 个。", needObsidian, obs.count());
        } else if (cry.count() < needCrystals) {
            this.error("末影水晶不够：需要 %d 个，只有 %d 个。", needCrystals, cry.count());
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
            this.info("开始建造：%d 个黑曜石，%d 个水晶。", needObsidian, needCrystals);
        }
    }

    private boolean hasSolidNeighbor(BlockPos pos, Set<BlockPos> placed) {
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = pos.relative(direction);

            if (placed.contains(neighbor)) {
                return true;
            }

            if (!this.mc.level.getBlockState(neighbor).canBeReplaced()) {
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

                if (!ok && task.retries() < 20) {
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
        }
    }

    private static boolean isFire(BlockState state) {
        return state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE);
    }

    private boolean isFree(BlockState state) {
        return state.canBeReplaced() || isFire(state);
    }

    private boolean placeObsidian(BlockPos pos) {
        BlockState state = this.mc.level.getBlockState(pos);

        if (isFire(state)) {
            BlockUtils.breakBlock(pos, this.swingHand.get());
            return false;
        }

        if (!state.canBeReplaced()) {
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

        BlockState state = this.mc.level.getBlockState(pos);

        if (isFire(state)) {
            BlockUtils.breakBlock(pos, this.swingHand.get());
            return false;
        }

        if (!state.canBeReplaced()) {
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
            this.info("已清除上一次的结构。");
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
        None;

        @Override
        public String toString() {
            return switch (this) {
                case Corners4 -> "四角(4个)";
                case Ring8 -> "外圈(8个)";
                case Top4 -> "顶部四角(4个)";
                case None -> "不放水晶";
            };
        }
    }

    private record Task(BlockPos pos, boolean crystal, int retries) {
    }
}
