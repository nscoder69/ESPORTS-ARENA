package com.esports.dto.arena;

import com.esports.entity.ArenaAdvancementType;
import com.esports.entity.ArenaMatchMode;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Editable per-arena scoring rules serialized into {@code arenas.scoring_config_json}
 * and snapshotted onto each generated round.
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ArenaScoringConfig {
    // Clash Squad defaults (supports 8-round / custom-room CS formats)
    private Integer csTargetRounds = 8;
    private BigDecimal csWinPoints = new BigDecimal("2.00");
    private BigDecimal csCloseLossPoints = new BigDecimal("0.50");
    private Integer csCloseLossMinRounds = 3;
    private BigDecimal csLossPoints = BigDecimal.ZERO;

    // Full Map defaults (PDF Section 2.4: 1st=12, 2nd=9, 3rd=8 ... 10th=1)
    private Map<Integer, BigDecimal> placementPoints = defaultPlacementTable();
    private BigDecimal killPoints = BigDecimal.ONE;
    private BigDecimal booyahBonus = BigDecimal.ZERO;

    public static Map<Integer, BigDecimal> defaultPlacementTable() {
        Map<Integer, BigDecimal> map = new LinkedHashMap<>();
        map.put(1, new BigDecimal("12.00"));
        map.put(2, new BigDecimal("9.00"));
        map.put(3, new BigDecimal("8.00"));
        map.put(4, new BigDecimal("7.00"));
        map.put(5, new BigDecimal("6.00"));
        map.put(6, new BigDecimal("5.00"));
        map.put(7, new BigDecimal("4.00"));
        map.put(8, new BigDecimal("3.00"));
        map.put(9, new BigDecimal("2.00"));
        map.put(10, new BigDecimal("1.00"));
        return map;
    }

    public static ArenaScoringConfig defaults() {
        return new ArenaScoringConfig();
    }

    public void normalizeForFormat(ArenaMatchMode mode, ArenaAdvancementType advancementType) {
        if (mode == ArenaMatchMode.CLASH_SQUAD && advancementType == ArenaAdvancementType.POINT_BASED) {
            this.csTargetRounds = 8;
        }
    }
}
