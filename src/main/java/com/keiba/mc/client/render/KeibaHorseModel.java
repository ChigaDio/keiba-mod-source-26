package com.keiba.mc.client.render;

import com.keiba.mc.entity.RaceHorseEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/**
 * 完全手続き生成の競走馬モデル(細い首・深い胸・絞れた腹・長い管・蹄・耳・たてがみ・多節の尾・顔の白斑層・鞍掛け布)。
 * テクスチャは 128x128。UV の割り当ては {@link HorseParts}(棚詰め)で決まり、{@link CoatPainter}
 * が同じ表で塗る。
 *
 * 座標系: モデル空間(px、y下向き、地面は y=24、前方は -z、+x が馬の左)。1ブロック=16px。
 * アニメーション: 歩き/トロット/ギャロップを速度で連続的にブレンド。脚は上腕/管/蹄の3節(後脚は大腿/飛節/蹄)。
 * ギャロップは4ビート(後脚→後脚→前脚→前脚、その後に浮遊相)。首は歩きで頷き、駆け足で伸びる。
 */
public class KeibaHorseModel extends EntityModel<KeibaHorseModel.RaceHorseRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(
            Identifier.fromNamespaceAndPath("keiba", "race_horse"), "main");

    private static final float TWO_PI = (float) (Math.PI * 2.0);
    private static final float DEG = (float) (Math.PI / 180.0);

    // 歩様ごとの脚の位相オフセット [FL, FR, HL, HR]
    private static final float[] OFF_WALK = { 0.25F, 0.75F, 0.00F, 0.50F };
    private static final float[] OFF_TROT = { 0.00F, 0.50F, 0.50F, 0.00F };
    private static final float[] OFF_GALLOP = { 0.50F, 0.65F, 0.00F, 0.15F };

    // 静止時の姿勢
    private static final float NECK_REST = 0.75F;
    private static final float HIND_UP_REST = -0.30F, HIND_LO_REST = 0.50F, HIND_HF_REST = -0.20F;

    private final ModelPart root;
    private final ModelPart neck, head, earL, earR, mark, forelock, blanket;
    private final ModelPart[] mane = new ModelPart[3];
    private final ModelPart tail1, tail2, tail3;
    // 見た目つきダミー馬の追加パーツ(ふつうの馬では非表示)
    private final ModelPart hornC, hornL, hornR, wingL, wingR, wingTipL, wingTipR;
    private final ModelPart[] spike = new ModelPart[4];
    // 脚 [FL, FR, HL, HR]
    private final ModelPart[] upper = new ModelPart[4];
    private final ModelPart[] lower = new ModelPart[4];
    private final ModelPart[] hoof = new ModelPart[4];

    public static final class RaceHorseRenderState extends LivingEntityRenderState {
        public float partialTick;
        public float eatAnim;
        public float standAnim;
        public float animSpeed;
        public float gaitPhase;
        public float netHeadYaw;
        public float headPitch;
        public float bodyScale;
        public com.keiba.core.Coat coat;
        public int silks;
        public int raceNumber;
        /** 地下のダミー馬の見た目("dragon#2" など。空 = ふつう) */
        public String look = "";
    }

    public KeibaHorseModel(ModelPart root) {
        super(root);
        this.root = root;
        this.neck = root.getChild("neck");
        this.head = neck.getChild("head");
        this.earL = head.getChild("ear_l");
        this.earR = head.getChild("ear_r");
        this.mark = head.getChild("mark");
        this.forelock = head.getChild("forelock");
        for (int i = 0; i < 3; i++)
            mane[i] = neck.getChild("mane" + i);
        this.hornC = head.getChild("horn_c");
        this.hornL = head.getChild("horn_l");
        this.hornR = head.getChild("horn_r");
        this.wingL = root.getChild("wing_l");
        this.wingR = root.getChild("wing_r");
        this.wingTipL = wingL.getChild("arm").getChild("tip");
        this.wingTipR = wingR.getChild("arm").getChild("tip");
        for (int i = 0; i < 4; i++)
            spike[i] = root.getChild("spike" + i);
        this.blanket = root.getChild("blanket");
        this.tail1 = root.getChild("tail1");
        this.tail2 = tail1.getChild("tail2");
        this.tail3 = tail2.getChild("tail3");
        String[] ln = { "fl", "fr", "hl", "hr" };
        for (int i = 0; i < 4; i++) {
            upper[i] = root.getChild(ln[i]);
            lower[i] = upper[i].getChild(ln[i] + "_lo");
            hoof[i] = lower[i].getChild(ln[i] + "_hf");
        }
    }

    // ================================================================ 形状
    private static CubeListBuilder cb(String part) {
        HorseParts.Box b = HorseParts.get(part);
        return CubeListBuilder.create().texOffs(b.u, b.v);
    }

    private static CubeListBuilder box(String part, float x, float y, float z) {
        HorseParts.Box b = HorseParts.get(part);
        return cb(part).addBox(x, y, z, b.w, b.h, b.d);
    }

    private static CubeListBuilder box(String part, float x, float y, float z, float grow) {
        HorseParts.Box b = HorseParts.get(part);
        return cb(part).addBox(x, y, z, b.w, b.h, b.d, new CubeDeformation(grow));
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();

        // --- 胴: 深い胸 / 絞れた腹 / 張った尻 ---
        root.addOrReplaceChild("chest", box("chest", -4.5F, -1F, -14F), PartPose.ZERO);
        root.addOrReplaceChild("barrel", box("barrel", -4F, 0F, -6F), PartPose.ZERO);
        root.addOrReplaceChild("croup", box("croup", -4.5F, -0.5F, 4F), PartPose.ZERO);

        // --- 鞍掛け布 ---
        root.addOrReplaceChild("blanket", box("blanket", -5F, -1F, -3.5F), PartPose.ZERO);

        // --- 首(胸の前上部から斜め前上へ) ---
        PartDefinition neck = root.addOrReplaceChild("neck", CubeListBuilder.create(),
                PartPose.offsetAndRotation(0F, 1F, -11.5F, NECK_REST, 0F, 0F));
        neck.addOrReplaceChild("neck_lo", box("neck_lo", -2.5F, -7F, -3.5F), PartPose.ZERO);
        neck.addOrReplaceChild("neck_up", box("neck_up", -2F, -12.5F, -2.5F), PartPose.ZERO);
        // たてがみ(首の背側 +z に3枚。同一平面の重なりを避けるため僅かに膨らませる)
        neck.addOrReplaceChild("mane0", box("mane", -0.5F, -2.5F, 0F, 0F), PartPose.offset(0F, -2.5F, 3.0F));
        neck.addOrReplaceChild("mane1", box("mane", -0.5F, -2.5F, 0F, 0.02F), PartPose.offset(0F, -7.5F, 2.2F));
        neck.addOrReplaceChild("mane2", box("mane", -0.5F, -2.5F, 0F, 0.04F), PartPose.offset(0F, -11.5F, 2.0F));

        // --- 頭(首の先。顔は -z 方向へ伸びる) ---
        PartDefinition head = neck.addOrReplaceChild("head", CubeListBuilder.create(), PartPose.offset(0F, -11.5F, 0F));
        head.addOrReplaceChild("skull", box("skull", -2.5F, -2.5F, -5F), PartPose.ZERO);
        head.addOrReplaceChild("muzzle", box("muzzle", -2F, -2.5F, -12F), PartPose.ZERO);
        head.addOrReplaceChild("lip", box("lip", -2F, -1.5F, -13F, 0.1F), PartPose.ZERO);
        head.addOrReplaceChild("mark", box("mark", -1.5F, -3F, -12F), PartPose.ZERO); // 顔の白斑層(上面に薄く)
        head.addOrReplaceChild("forelock", box("forelock", -1F, -3.5F, -3F), PartPose.ZERO);
        head.addOrReplaceChild("ear_r", box("ear", -1F, -4F, -0.5F),
                PartPose.offsetAndRotation(-1.7F, -2.3F, -0.5F, 0.15F, 0F, -0.15F));
        head.addOrReplaceChild("ear_l", box("ear", -1F, -4F, -0.5F),
                PartPose.offsetAndRotation(1.7F, -2.3F, -0.5F, 0.15F, 0F, 0.15F));

        // --- 追加パーツ: 角(正面・左右)・翼・背中のとげ ---
        head.addOrReplaceChild("horn_c", box("horn", -1F, -7F, -1F), PartPose.offsetAndRotation(0F, -2.3F, -3.6F, 0.9F, 0F, 0F));
        head.addOrReplaceChild("horn_l", box("horn", -1F, -7F, -1F), PartPose.offsetAndRotation(1.7F, -2.3F, -2.2F, 0.45F, 0F, -0.35F));
        head.addOrReplaceChild("horn_r", box("horn", -1F, -7F, -1F), PartPose.offsetAndRotation(-1.7F, -2.3F, -2.2F, 0.45F, 0F, 0.35F));
        for (int sgn = 0; sgn < 2; sgn++) {
            boolean left = sgn == 0;
            float dir = left ? 1F : -1F;
            PartDefinition w = root.addOrReplaceChild(left ? "wing_l" : "wing_r", CubeListBuilder.create(), PartPose.offset(dir * 3.5F, -0.5F, -5F));
            PartDefinition arm = w.addOrReplaceChild("arm", box("wing_arm", left ? 0F : -10F, -1F, -1F), PartPose.ZERO);
            arm.addOrReplaceChild("mem", box("wing_mem", left ? 0F : -12F, 0F, -2F), PartPose.ZERO);
            PartDefinition tip = arm.addOrReplaceChild("tip", CubeListBuilder.create(), PartPose.offset(dir * 10F, 0F, 0F));
            tip.addOrReplaceChild("tipmem", box("wing_tip", left ? 0F : -9F, 0F, -1F), PartPose.ZERO);
        }
        for (int i = 0; i < 4; i++)
            root.addOrReplaceChild("spike" + i, box("spike", -1F, -5F, -1F), PartPose.offsetAndRotation(0F, -0.6F, -9F + 5.5F * i, i * 0.08F - 0.1F, 0F, 0F));

        // --- 尾(3節) ---
        PartDefinition t1 = root.addOrReplaceChild("tail1", box("tail1", -1.5F, -0.5F, -1.5F),
                PartPose.offsetAndRotation(0F, 1F, 12.5F, 0.9F, 0F, 0F));
        PartDefinition t2 = t1.addOrReplaceChild("tail2", box("tail2", -1.5F, -0.5F, -1.5F, 0.02F),
                PartPose.offsetAndRotation(0F, 4.5F, 0F, -0.55F, 0F, 0F));
        t2.addOrReplaceChild("tail3", box("tail3", -1F, -0.5F, -1F, 0.04F),
                PartPose.offsetAndRotation(0F, 5.5F, 0F, -0.3F, 0F, 0F));

        // --- 脚 ---
        float[] lx = { 2.3F, -2.3F, 2.4F, -2.4F };
        String[] ln = { "fl", "fr", "hl", "hr" };
        for (int i = 0; i < 4; i++) {
            boolean front = i < 2;
            PartDefinition up;
            if (front) {
                up = root.addOrReplaceChild(ln[i], box(ln[i] + "_upper", -2F, 0F, -2F),
                        PartPose.offset(lx[i], 9F, -9.5F));
                PartDefinition lo = up.addOrReplaceChild(ln[i] + "_lo", box(ln[i] + "_lower", -1.5F, 0F, -1.5F),
                        PartPose.offset(0F, 6F, 0F));
                lo.addOrReplaceChild(ln[i] + "_hf", box(ln[i] + "_hoof", -2F, 0F, -2F), PartPose.offset(0F, 7F, 0F));
            } else {
                up = root.addOrReplaceChild(ln[i], box(ln[i] + "_upper", -2F, 0F, -2.5F),
                        PartPose.offsetAndRotation(lx[i], 7.5F, 9F, HIND_UP_REST, 0F, 0F));
                PartDefinition lo = up.addOrReplaceChild(ln[i] + "_lo", box(ln[i] + "_lower", -1.5F, 0F, -1.5F),
                        PartPose.offsetAndRotation(0F, 8F, 0F, HIND_LO_REST, 0F, 0F));
                lo.addOrReplaceChild(ln[i] + "_hf", box(ln[i] + "_hoof", -2F, 0F, -2F),
                        PartPose.offsetAndRotation(0F, 7F, 0F, HIND_HF_REST, 0F, 0F));
            }
        }
        return LayerDefinition.create(mesh, HorseParts.TEX_W, HorseParts.TEX_H);
    }

    // ================================================================ アニメーション
    private static float lerp3(float a, float b, float c, float g) {
        return g < 1F ? Mth.lerp(g, a, b) : Mth.lerp(g - 1F, b, c);
    }

    @Override
    public void setupAnim(RaceHorseRenderState state) {
        float speed = state.animSpeed;
        float ph = state.gaitPhase;
        float ageInTicks = state.ageInTicks;
        float netHeadYaw = state.netHeadYaw;
        float headPitch = state.headPitch;
        float w = Math.clamp(speed / 0.5F, 0F, 1F); // 動き出しの係数(止まると脚が静止姿勢へ戻る)
        float g = speed < 2.2F ? 0F : speed < 5F ? (speed - 2.2F) / 2.8F : speed < 8F ? 1F + (speed - 5F) / 3F : 2F;
        float gT = Math.clamp(g - 1F, 0F, 1F); // ギャロップ度
        float g01 = Math.clamp(g / 2F, 0F, 1F); // 速さ全体 0..1
        float tw = Math.max(0F, 1F - Math.abs(g - 1F)); // トロット度
        float eat = Math.clamp(state.eatAnim, 0F, 1F);
        float stand = Math.clamp(state.standAnim, 0F, 1F);

        // ---- 脚 ----
        float ampF = lerp3(0.42F, 0.65F, 0.95F, g), ampH = lerp3(0.38F, 0.55F, 0.85F, g);
        float flexF = lerp3(0.70F, 1.00F, 1.55F, g), flexH = lerp3(0.60F, 0.90F, 1.30F, g);
        for (int i = 0; i < 4; i++) {
            boolean front = i < 2;
            float off = lerp3(OFF_WALK[i], OFF_TROT[i], OFF_GALLOP[i], g);
            float a = (ph + off) * TWO_PI;
            float s = Mth.sin(a), c = Mth.cos(a);
            float amp = front ? ampF : ampH;
            float fl = Math.max(0F, c); // 脚が前へ運ばれている間だけ関節を曲げる
            float bias = front ? -0.18F * gT : 0.12F * gT;
            if (front) {
                upper[i].xRot = w * (-amp * s + bias) - 1.1F * stand;
                lower[i].xRot = w * flexF * fl + 1.4F * stand;
                hoof[i].xRot = -0.45F * w * flexF * fl * 0.6F;
            } else {
                upper[i].xRot = HIND_UP_REST + w * (-amp * s + bias);
                lower[i].xRot = HIND_LO_REST + w * flexH * fl;
                hoof[i].xRot = HIND_HF_REST - 0.35F * w * flexH * fl * 0.6F;
            }
        }

        // ---- 胴の上下動・ピッチ ----
        float bob = Mth.sin(ph * TWO_PI * 2F) * 0.25F * w * (1F - Math.min(1F, g))
                - Math.abs(Mth.sin(ph * TWO_PI * 2F)) * 0.9F * tw
                - Math.max(0F, Mth.sin((ph + 0.3F) * TWO_PI)) * 2.0F * gT;
        float pitch = Mth.sin((ph + 0.1F) * TWO_PI) * 0.045F * gT - 0.8F * stand;
        root.xRot = pitch;
        // 後ろ足の蹄(y=24, z=8)を支点にピッチさせる
        if (Math.abs(pitch) > 0.001F) {
            float cs = Mth.cos(pitch), sn = Mth.sin(pitch);
            root.y = bob + 24F - (24F * cs - 8F * sn);
            root.z = 8F - (24F * sn + 8F * cs);
        } else {
            root.y = bob;
            root.z = 0F;
        }

        // ---- 首・頭 ----
        float breathe = Mth.sin(ageInTicks * 0.09F) * 0.02F;
        float nod = Mth.sin(ph * TWO_PI) * 0.06F * w * (1F - Math.min(1F, g))
                + Mth.sin((ph + 0.05F) * TWO_PI) * 0.07F * gT;
        float neckBase = NECK_REST + 0.25F * g01 + breathe + nod;
        float headBase = -0.05F - 0.35F * g01 + Math.clamp(headPitch, -40F, 40F) * DEG * 0.35F;
        neck.xRot = Mth.lerp(eat, neckBase, 2.6F); // 草を食む: 首を前下へ
        head.xRot = Mth.lerp(eat, headBase, -1.2F);
        float yaw = Math.clamp(netHeadYaw, -45F, 45F) * DEG;
        neck.yRot = yaw * 0.4F;
        head.yRot = yaw * 0.3F;

        // ---- 耳(駆け足では後ろへ倒す) ----
        float earBase = 0.15F - 0.65F * gT + 0.3F * eat;
        earL.xRot = earBase + Mth.sin(ageInTicks * 0.21F) * 0.04F;
        earR.xRot = earBase + Mth.sin(ageInTicks * 0.21F + 2.1F) * 0.04F;
        earL.zRot = 0.15F + Mth.sin(ageInTicks * 0.13F) * 0.05F;
        earR.zRot = -0.15F + Mth.sin(ageInTicks * 0.13F + 1.3F) * 0.05F;

        // ---- たてがみ・前髪 ----
        for (int k = 0; k < 3; k++) {
            mane[k].xRot = 0.05F + g01 * 0.35F + Mth.sin(ageInTicks * 0.30F + k * 1.3F) * 0.08F * (0.4F + g01);
            mane[k].zRot = Mth.sin(ageInTicks * 0.17F + k) * 0.04F;
        }
        forelock.xRot = Mth.sin(ageInTicks * 0.2F) * 0.04F;

        // ---- 尾 ----
        float gust = Mth.sin(ph * TWO_PI * 2F) * 0.06F * w;
        tail1.xRot = Mth.lerp(g01, 0.9F, 1.45F) + Mth.sin(ageInTicks * 0.07F) * 0.05F + gust - 0.4F * stand;
        tail1.zRot = Mth.sin(ageInTicks * 0.05F) * 0.10F * (1F - g01) + Mth.sin(ageInTicks * 0.6F) * 0.05F * g01;
        tail2.xRot = Mth.lerp(g01, -0.55F, 0.0F) + Mth.sin(ageInTicks * 0.5F + 1F) * 0.10F * (0.3F + g01);
        tail3.xRot = Mth.lerp(g01, -0.3F, -0.1F) + Mth.sin(ageInTicks * 0.5F + 2F) * 0.12F * (0.3F + g01);

        // ---- 見た目つきダミー馬: 翼・角・とげ ----
        com.keiba.core.DummyLook lk = com.keiba.core.DummyLook.of(state.look);
        boolean hasWing = lk.wings > 0;
        wingL.visible = hasWing;
        wingR.visible = hasWing;
        hornC.visible = lk.horns == 1;
        hornL.visible = lk.horns == 2;
        hornR.visible = lk.horns == 2;
        for (ModelPart sp : spike)
            sp.visible = lk.spikes;
        if (hasWing) {
            float spread = Math.clamp(0.30F + 0.70F * g01 + 0.35F * stand, 0F, 1F);
            float rate = ageInTicks * (0.22F + 0.35F * g01);
            float flap = Mth.sin(rate) * (0.10F + 0.40F * spread);
            float zl = Mth.lerp(spread, 1.15F, -0.55F) + flap;   // 左: 正で下へ垂れる
            wingL.zRot = zl;
            wingR.zRot = -zl;
            wingL.yRot = 0.35F - 0.25F * spread;
            wingR.yRot = -(0.35F - 0.25F * spread);
            float tz = Mth.sin(rate - 0.8F) * 0.35F * spread + 0.2F * (1F - spread);
            wingTipL.zRot = tz;
            wingTipR.zRot = -tz;
        }
        for (int k = 0; k < spike.length; k++)
            spike[k].xRot = k * 0.08F - 0.1F + 0.1F * g01 + Mth.sin(ageInTicks * 0.3F + k) * 0.02F;

        // ---- 表示切り替え ----
        blanket.visible = state.silks != 0;
        mark.visible = state.coat != null && !state.coat.key().isEmpty();
    }

}
