package com.analyzertensor.tis.classification;

import com.analyzertensor.tis.common.enums.DocumentRole;
import java.util.Comparator;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Resolves contractual precedence ranks (1–8, with 1 as highest authority)
 * from classified {@link DocumentRole} values in alignment with {@code ARCHITECTURE.md}.
 */
@Component
public class PrecedenceRankResolver {

    private static final Map<DocumentRole, Short> ROLE_TO_RANK = Map.ofEntries(
            Map.entry(DocumentRole.CORRIGENDUM, (short) 1),
            Map.entry(DocumentRole.SPECIAL_CONDITIONS, (short) 2),
            Map.entry(DocumentRole.DATA_SHEET, (short) 3),
            Map.entry(DocumentRole.TECHNICAL_SPECIFICATION, (short) 4),
            Map.entry(DocumentRole.DRAWING, (short) 5),
            Map.entry(DocumentRole.BOQ, (short) 6),
            Map.entry(DocumentRole.GENERAL_CONDITIONS, (short) 7),
            Map.entry(DocumentRole.STANDARD_CODE, (short) 8)
    );

    public Short resolveRank(DocumentRole role) {
        if (role == null) {
            return null;
        }
        return ROLE_TO_RANK.get(role);
    }

    /**
     * Compares two precedence ranks where rank 1 has highest authority and {@code null}
     * represents an unranked document with lower precedence than ranks 1–8.
     *
     * @return negative if {@code rankA} outranks {@code rankB}, 0 if equal, positive if lower.
     */
    public int comparePrecedence(Short rankA, Short rankB) {
        if (rankA == null && rankB == null) {
            return 0;
        }
        if (rankA == null) {
            return 1;
        }
        if (rankB == null) {
            return -1;
        }
        return Short.compare(rankA, rankB);
    }

    public Comparator<Short> precedenceComparator() {
        return this::comparePrecedence;
    }

    public String describeRank(DocumentRole role, Short rank) {
        String roleLabel = role == null ? DocumentRole.UNKNOWN.name() : role.name();
        return rank == null
                ? roleLabel + " (unranked)"
                : roleLabel + " (rank " + rank + ")";
    }
}
