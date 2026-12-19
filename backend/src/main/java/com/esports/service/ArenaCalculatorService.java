package com.esports.service;

import com.esports.dto.arena.ArenaEliminationRules;
import com.esports.dto.arena.ArenaRoundPreviewDto;
import com.esports.dto.arena.ArenaScoringConfig;
import com.esports.dto.arena.ArenaSelectModeRequest;
import com.esports.entity.*;
import com.esports.repository.ArenaRepository;
import com.esports.repository.ArenaRoundRepository;
import com.esports.repository.ArenaTeamRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Service
@RequiredArgsConstructor
public class ArenaCalculatorService {

    private final ArenaRepository arenaRepository;
    private final ArenaTeamRepository arenaTeamRepository;
    private final ArenaRoundRepository arenaRoundRepository;
    private final ArenaAuditService auditService;

    @Transactional(readOnly = true)
    public ArenaRoundPreviewDto previewSchedule(
            UUID arenaId,
            ArenaMatchMode modeOverride,
            ArenaAdvancementType advOverride,
            Integer matchesPerTeamOverride,
            Integer lobbySizeOverride,
            Integer totalRoundsOverride,
            String adminEmail) {
        auditService.verifyAdmin(adminEmail);
        Arena arena = arenaRepository.findByIdAndIsDeletedFalse(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        List<ArenaTeam> teams = arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arenaId);
        int activeCount = (int) teams.stream()
                .filter(t -> t.getStatus() != ArenaTeamStatus.ELIMINATED)
                .count();

        ArenaMatchMode mode = modeOverride != null ? modeOverride
                : (arena.getMatchMode() != null ? arena.getMatchMode() : ArenaMatchMode.FULL_MAP);
        ArenaAdvancementType adv = advOverride != null ? advOverride : arena.getAdvancementType();
        int lobbySize = lobbySizeOverride != null && lobbySizeOverride >= 2
                ? lobbySizeOverride
                : (arena.getLobbySize() != null && arena.getLobbySize() >= 2 ? arena.getLobbySize() : 13);
        int matchesPerTeam = matchesPerTeamOverride != null && matchesPerTeamOverride >= 1
                ? matchesPerTeamOverride
                : (arena.getMatchesPerTeam() != null && arena.getMatchesPerTeam() >= 1 ? arena.getMatchesPerTeam() : 3);
        int restGap = arena.getRestGapMinutes() != null ? arena.getRestGapMinutes() : 10;
        ArenaEliminationRules rules = auditService.parseEliminationRules(arena.getRulesJson());

        List<String> warnings = new ArrayList<>();
        if (activeCount < 2) {
            warnings.add("At least 2 teams are required to generate matches (currently " + activeCount + ").");
        }

        List<Integer> lobbySizes = new ArrayList<>();
        int lobbiesPerRound = 0;
        int regularMatchesPerRound = 0;
        boolean unpaired = false;
        boolean filler = false;
        boolean challenge = false;
        int suggestedRounds;

        if (mode == ArenaMatchMode.CLASH_SQUAD) {
            regularMatchesPerRound = activeCount / 2;
            lobbiesPerRound = regularMatchesPerRound;
            unpaired = activeCount >= 3 && activeCount % 2 != 0;
            if (unpaired) {
                if (adv == ArenaAdvancementType.POINT_BASED) {
                    filler = true;
                    lobbiesPerRound += 1;
                    warnings.add("Odd team count (" + activeCount + "): extra FILLER match counts for BOTH teams while both still have matches left ("
                            + matchesPerTeam + "/team); completed teams sit out later rounds"
                            + ((activeCount * matchesPerTeam) % 2 != 0 ? ", with 1 final single-sided volunteer match so the last team finishes cleanly." : "."));
                } else {
                    challenge = true;
                    lobbiesPerRound += 1;
                    warnings.add("Odd team count (" + activeCount + "): 1 CHALLENGE match will be scheduled after a " + restGap + " min rest gap against an unchallenged opponent.");
                }
            }
            for (int i = 0; i < regularMatchesPerRound; i++) {
                lobbySizes.add(2);
            }
            if (unpaired) {
                lobbySizes.add(2);
            }
            if (totalRoundsOverride != null && totalRoundsOverride > 0) {
                suggestedRounds = totalRoundsOverride;
            } else if (adv == ArenaAdvancementType.POINT_BASED) {
                suggestedRounds = matchesPerTeam;
            } else {
                suggestedRounds = activeCount >= 2 ? (int) Math.ceil(Math.log(activeCount) / Math.log(2)) : 1;
            }
        } else {
            lobbySizes = computeBalancedLobbySizes(activeCount, lobbySize);
            lobbiesPerRound = lobbySizes.size();
            regularMatchesPerRound = lobbiesPerRound;

            if (activeCount >= 2 && activeCount < lobbySize) {
                warnings.add("Active teams (" + activeCount + ") fit in a single lobby of " + activeCount + ".");
            }
            if (lobbySizes.size() > 1) {
                int minLobby = Collections.min(lobbySizes);
                int maxLobby = Collections.max(lobbySizes);
                if (minLobby != maxLobby) {
                    warnings.add("Lobbies balanced across " + lobbiesPerRound + " rooms (sizes " + minLobby + "–" + maxLobby + ", max difference 1).");
                }
            }

            if (totalRoundsOverride != null && totalRoundsOverride > 0) {
                suggestedRounds = totalRoundsOverride;
            } else if (adv == ArenaAdvancementType.POINT_BASED) {
                suggestedRounds = matchesPerTeam;
            } else {
                suggestedRounds = estimateFullMapEliminationRounds(activeCount, lobbySize, rules);
            }

            if (adv == ArenaAdvancementType.ELIMINATION
                    && rules.getAdvanceTopN() == null
                    && rules.getAdvancePercentage() == null
                    && rules.getTopKPerLobby() == null
                    && rules.getEliminateBottomN() == null
                    && rules.getMinPointsThreshold() == null) {
                warnings.add("No automatic elimination cutoff rule set; Admin will confirm survivors manually after each round.");
            }
        }

        if (arenaRoundRepository.countByArenaIdAndIsDeletedFalse(arenaId) > 0) {
            warnings.add("Rounds already exist. Preview reflects remaining active teams (" + activeCount + ").");
        }

        int avgMatchMins = mode == ArenaMatchMode.CLASH_SQUAD ? 12 : 20;
        int estMinutes = Math.max(1, suggestedRounds) * (avgMatchMins + restGap);

        return ArenaRoundPreviewDto.builder()
                .activeTeamCount(activeCount)
                .matchMode(mode)
                .advancementType(adv)
                .lobbySize(lobbySize)
                .matchesPerTeam(matchesPerTeam)
                .suggestedRounds(suggestedRounds)
                .lobbiesPerRound(lobbiesPerRound)
                .regularMatchesPerRound(regularMatchesPerRound)
                .willHaveUnpairedTeam(unpaired)
                .willCreateFillerMatch(filler)
                .willCreateChallengeMatch(challenge)
                .lobbySizesPreview(lobbySizes)
                .estimatedDurationMinutes(estMinutes)
                .warnings(warnings)
                .build();
    }

    @Transactional
    public Arena selectMode(UUID arenaId, ArenaSelectModeRequest req, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        if (arena.getStatus() != ArenaStatus.REGISTRATION_CLOSED && arena.getStatus() != ArenaStatus.MODE_SELECTED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Mode Selection Wizard is available only after registration is closed and before rounds begin");
        }
        if (arenaRoundRepository.countByArenaIdAndIsDeletedFalse(arenaId) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot switch Arena mode after Round 1 has been generated");
        }
        if (req.getMatchMode() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Match mode (CLASH_SQUAD or FULL_MAP) is required");
        }

        Map<String, Object> before = Map.of(
                "status", arena.getStatus().name(),
                "matchMode", String.valueOf(arena.getMatchMode()),
                "advancementType", String.valueOf(arena.getAdvancementType())
        );

        arena.setMatchMode(req.getMatchMode());
        if (req.getAdvancementType() != null) {
            arena.setAdvancementType(req.getAdvancementType());
        }
        if (req.getMatchesPerTeam() != null && req.getMatchesPerTeam() >= 1) {
            arena.setMatchesPerTeam(req.getMatchesPerTeam());
        }
        if (req.getLobbySize() != null && req.getLobbySize() >= 2) {
            arena.setLobbySize(req.getLobbySize());
        } else if (req.getMatchMode() == ArenaMatchMode.CLASH_SQUAD) {
            arena.setLobbySize(2);
        }
        if (req.getFinalistCount() != null && req.getFinalistCount() >= 2) {
            arena.setFinalistCount(req.getFinalistCount());
        } else if (req.getMatchMode() == ArenaMatchMode.FULL_MAP && arena.getFinalistCount() == null) {
            arena.setFinalistCount(arena.getLobbySize());
        }
        if (req.getTotalRounds() != null && req.getTotalRounds() >= 1) {
            arena.setTotalRounds(req.getTotalRounds());
        }
        if (req.getRestGapMinutes() != null && req.getRestGapMinutes() >= 0) {
            arena.setRestGapMinutes(req.getRestGapMinutes());
        }
        if (req.getShuffleStrategy() != null) {
            arena.setShuffleStrategy(req.getShuffleStrategy());
        }
        ArenaScoringConfig scoring = req.getScoringConfig() != null
                ? req.getScoringConfig()
                : auditService.parseScoringConfig(arena.getScoringConfigJson());
        scoring.normalizeForFormat(arena.getMatchMode(), arena.getAdvancementType());
        arena.setScoringConfigJson(auditService.toJson(scoring));
        if (req.getEliminationRules() != null) {
            arena.setRulesJson(auditService.toJson(req.getEliminationRules()));
        }
        arena.setStatus(ArenaStatus.MODE_SELECTED);

        Arena saved = arenaRepository.save(arena);
        auditService.log(saved, admin, "MODE_SELECTED", before, Map.of(
                "status", saved.getStatus().name(),
                "matchMode", saved.getMatchMode().name(),
                "advancementType", saved.getAdvancementType().name(),
                "lobbySize", saved.getLobbySize(),
                "matchesPerTeam", String.valueOf(saved.getMatchesPerTeam())
        ), "Mode & format confirmed");
        return saved;
    }

    /**
     * Splits {@code totalTeams} into balanced Full Map lobbies obeying:
     * 1) no lobby smaller than 2 teams (whenever {@code totalTeams >= 2}),
     * 2) difference between largest and smallest lobby never exceeds 1.
     */
    public static List<Integer> computeBalancedLobbySizes(int totalTeams, int maxLobbySize) {
        if (totalTeams <= 0) {
            return List.of();
        }
        if (totalTeams <= Math.max(2, maxLobbySize)) {
            return List.of(totalTeams);
        }
        int effectiveCap = Math.max(2, maxLobbySize);
        int lobbyCount = (int) Math.ceil((double) totalTeams / effectiveCap);
        // Never allow any 1-team lobby (minimum 2 teams per lobby)
        if (totalTeams / lobbyCount < 2) {
            lobbyCount = Math.max(1, totalTeams / 2);
        }
        int base = totalTeams / lobbyCount;
        int rem = totalTeams % lobbyCount;
        List<Integer> sizes = new ArrayList<>(lobbyCount);
        for (int i = 0; i < lobbyCount; i++) {
            sizes.add(i < rem ? base + 1 : base);
        }
        return sizes;
    }

    private int estimateFullMapEliminationRounds(int activeCount, int lobbySize, ArenaEliminationRules rules) {
        if (activeCount <= Math.max(2, lobbySize)) {
            return 1;
        }
        int count = activeCount;
        int rounds = 0;
        while (count > lobbySize && rounds < 12) {
            rounds++;
            int nextCount;
            if (rules.getAdvanceTopN() != null && rules.getAdvanceTopN() > 0) {
                nextCount = Math.min(count - 1, rules.getAdvanceTopN());
            } else if (rules.getTopKPerLobby() != null && rules.getTopKPerLobby() > 0) {
                int lobbies = computeBalancedLobbySizes(count, lobbySize).size();
                nextCount = Math.min(count - 1, lobbies * rules.getTopKPerLobby());
            } else if (rules.getAdvancePercentage() != null && rules.getAdvancePercentage().doubleValue() > 0) {
                nextCount = Math.max(2, (int) Math.ceil(count * (rules.getAdvancePercentage().doubleValue() / 100.0)));
                if (nextCount >= count) nextCount = count - 1;
            } else {
                nextCount = Math.max(lobbySize, count / 2);
            }
            if (nextCount >= count) {
                nextCount = count - 1;
            }
            count = Math.max(1, nextCount);
            if (count <= lobbySize) {
                rounds++; // Final lobby match to crown Champion
                break;
            }
        }
        return Math.max(1, rounds);
    }
}
