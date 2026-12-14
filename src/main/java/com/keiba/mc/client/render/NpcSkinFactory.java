package com.keiba.mc.client.render;

import com.keiba.mc.entity.KeibaNpcEntity;
import net.minecraft.resources.Identifier;

import java.util.LinkedHashMap;
import java.util.Map;

/** ロール+勝負服色ごとの NPC スキン(64x64)を生成してキャッシュする(クライアント、レンダースレッド専用)。 */
public final class NpcSkinFactory {
    private NpcSkinFactory() {
    }

    private static final int MAX_ENTRIES = 64;

    private static final Map<String, Identifier> CACHE = new LinkedHashMap<>(64, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Identifier> eldest) {
            if (size() > MAX_ENTRIES) {
                DynTex.release(eldest.getValue());
                return true;
            }
            return false;
        }
    };

    public static Identifier get(KeibaNpcEntity.Role role, int silks) {
        return get(role, silks, "");
    }

    /** silkCode: 騎手の勝負服(柄つき)。空なら silks の無地。 */
    public static Identifier get(KeibaNpcEntity.Role role, int silks, String silkCode) {
        // 騎手と観客以外は色を使わないのでキーに含めない
        int s = role == KeibaNpcEntity.Role.JOCKEY || role == KeibaNpcEntity.Role.SPECTATOR || role == KeibaNpcEntity.Role.TIPSTER || role == KeibaNpcEntity.Role.BANK_GUARD || role == KeibaNpcEntity.Role.GANG_MEMBER ? silks : 0;
        String code = (role == KeibaNpcEntity.Role.JOCKEY || role == KeibaNpcEntity.Role.GANG_MEMBER) && silkCode != null ? silkCode : "";
        String key = role.name() + "|" + s + "|" + code;
        Identifier id = CACHE.get(key);
        if (id == null) {
            int[] px;
            if (role == KeibaNpcEntity.Role.GANG_MEMBER) {
                int look = 0;
                try { look = code.startsWith("g") ? Integer.parseInt(code.substring(1)) : 0; } catch (NumberFormatException e) { /* 既定の見た目 */ }
                px = SkinPainter.paintGang(look, s);
            } else if (role == KeibaNpcEntity.Role.BANK_TELLER) {
                px = SkinPainter.paintTeller();
            } else px = SkinPainter.paint(role.ordinal(), s,
                    code.isEmpty() ? null : com.keiba.core.Livery.Silks.fromCode(code));
            id = DynTex.register("dyn/npc/" + DynTex.hashId(key), px, SkinPainter.W, SkinPainter.H);
            CACHE.put(key, id);
        }
        return id;
    }

    public static void clear() {
        for (Identifier id : CACHE.values())
            DynTex.release(id);
        CACHE.clear();
    }
}
