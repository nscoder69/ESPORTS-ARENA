package com.esports.dto.arena;

import lombok.Data;

import java.math.BigDecimal;

/**
 * Editable elimination / advancement rules serialized into {@code arenas.rules_json}
 * and snapshotted onto each generated round.
 */
@Data
public class ArenaEliminationRules {
    /** Fixed number of teams to advance globally when set (>0). */
    private Integer advanceTopN;
    /** Percentage of active teams to advance (e.g. 50 means top 50%). */
    private BigDecimal advancePercentage;
    /** Minimum cumulative or round points required to survive. */
    private BigDecimal minPointsThreshold;
    /** Fixed bottom-N global elimination count when set. */
    private Integer eliminateBottomN;
    /** For Full Map multi-lobby elimination: top K per lobby advance automatically. */
    private Integer topKPerLobby;
    /** Auto-eliminate teams with 0 points in the round (if enabled). */
    private Boolean autoEliminateZeroPoints = false;
    /** When true for Point-Based Clash Squad (>=4 teams), League advances Top 4 into a 5-match Playoff bracket. */
    private Boolean playoffsEnabled = false;
    /** STATS_FIRST (Points->Booyahs->RD->H2H, match only if still deadlocked) or MATCH_ON_POINTS_TIE. */
    private String tieBreakerMode = "STATS_FIRST";
    /** Custom display label summarizing elimination format for UI. */
    private String summary;

    public static ArenaEliminationRules defaults() {
        return new ArenaEliminationRules();
    }
}
