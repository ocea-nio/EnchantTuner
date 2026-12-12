package io.github.oceanio.enchanttuner.feature.tuning;

/** Events that can activate a YAML configured enchant effect. */
public enum EffectTrigger {
    BLOCK_BREAK,
    MELEE_ATTACK,
    ENTITY_KILL,
    // ===== 特殊武器エンチャント（2026-12-10追加） =====
    /** Periodic tick dispatched by TuningFeature for held-item auras. */
    PASSIVE_TICK;

    /**
     * YAML のトリガー名を変換する。未知の値（YAML だけ先に更新され jar が旧版、等）では
     * 例外を投げず null を返す。呼び出し側（EnchantPool）は警告を出してその定義を
     * スキップすること（2026-12-10：PASSIVE_TICK 不整合で起動時例外になった事故への対応）。
     */
    public static EffectTrigger fromConfig(String value) {
        if (value == null) return null;
        try {
            return valueOf(value.trim().toUpperCase().replace('-', '_'));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
