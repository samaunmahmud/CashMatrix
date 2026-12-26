package com.expensetracker.expensetracker.service.transfers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Finds money the user moved between two of their own accounts.
 *
 * <p>A transfer reaches us as two unrelated rows: money leaving one account and
 * the same money arriving in another. Counted as they come, £500 swept into
 * savings looks like £500 of spending <em>and</em> £500 of income, which is what
 * every chart in this app did before this class existed.
 *
 * <p>The rules, in order:
 * <ol>
 *   <li>The two legs must be in <em>different</em> accounts the same user owns, in
 *       the same currency, for exactly equal and opposite amounts, no more than
 *       {@link #WINDOW_DAYS} days apart. Actual Budget pairs its own transfers on
 *       the same exactly-inverted-amount rule
 *       (https://actualbudget.org/docs/transactions/transfers/).</li>
 *   <li>Each leg belongs to at most one pair. Where several pairings are possible
 *       we take the one with the most pairs, then the smallest total date gap,
 *       then — if pairings still tie — the one that reads smallest as a list of
 *       (outgoing id, incoming id). That last rule only exists so the answer is
 *       the same every time it is worked out.</li>
 *   <li>Each pair is then scored, and only a pair that scores well enough and had
 *       no equally good rival is linked without asking. The rest are offered to
 *       the user as suggestions.</li>
 * </ol>
 *
 * <p>Amounts follow Plaid's convention: money out of an account is positive and
 * money in is negative (https://plaid.com/docs/api/products/transactions/).
 *
 * <p>No Spring, no JPA, no third-party code: it takes {@link Leg} records and
 * returns {@link Pair} records, so it can be tested on its own and compared
 * against the Python reference in {@code tools/transfer_matching_reference.py}.
 */
public final class TransferMatcher {

    /** How far apart the two legs may be dated. Four days covers a Friday payment
     *  that lands on the Monday; five was chosen against because a monthly
     *  standing order of a round amount starts colliding with the next one. */
    public static final int WINDOW_DAYS = 4;

    static final int HIGH = 60;
    static final int MEDIUM = 35;
    /** Points for a gap of 0, 1, 2 ... days. One entry per day inside the window,
     *  so widening the window means deciding what the extra day is worth. */
    private static final int[] GAP_POINTS = {40, 30, 20, 10, 5};

    static {
        if (GAP_POINTS.length != WINDOW_DAYS + 1) {
            throw new IllegalStateException(
                    "Every day inside the window needs a score: " + GAP_POINTS.length
                            + " scores for a window of " + WINDOW_DAYS + " days");
        }
    }
    private static final int HINT_ONE_LEG = 30;
    private static final int HINT_BOTH_LEGS = 40;
    private static final int CARD_PAYMENT_SHAPE = 10;
    private static final int AMBIGUITY_PENALTY = 30;

    /** Plaid's personal finance categories for money leaving an account towards
     *  another of the user's own, from the PFCv2 taxonomy at
     *  https://plaid.com/docs/transactions/pfc-migration/ */
    private static final String[] OUT_HINTS = {"TRANSFER_OUT", "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT"};
    private static final String[] IN_HINTS = {"TRANSFER_IN", "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT"};

    /** Beyond this many legs of one amount in one currency, the exact search is
     *  not worth the time, so we fall back to taking the closest pairs first. */
    static final int EXACT_SEARCH_LIMIT = 10;

    private TransferMatcher() {
    }

    /** How sure we are, which decides whether the user is asked. */
    public enum Confidence { HIGH, MEDIUM, LOW }

    /**
     * One side of a possible transfer.
     *
     * @param id          the transaction's own id
     * @param accountId   the account it sits in
     * @param accountType Plaid's account type, e.g. {@code depository} or {@code credit}
     * @param currency    ISO currency code; legs in different currencies never pair
     * @param amount      signed, Plaid's way round: out is positive
     * @param date        the transaction date
     * @param category    the bank's category, used only as a hint, may be null
     */
    public record Leg(long id, long accountId, String accountType, String currency,
                      BigDecimal amount, LocalDate date, String category) {
        public Leg {
            Objects.requireNonNull(amount, "amount");
            Objects.requireNonNull(date, "date");
            if (amount.signum() == 0) {
                throw new IllegalArgumentException("A transaction for nothing cannot be half of a transfer");
            }
        }

        public boolean outgoing() {
            return amount.signum() > 0;
        }
    }

    /**
     * Two legs we believe are the same money.
     *
     * @param linked true when this is taken as a transfer without asking the user
     */
    public record Pair(long outgoingId, long incomingId, int gapDays, int points,
                       Confidence confidence, boolean ambiguous, boolean linked) {
    }

    /** True when these two legs could be the two halves of one transfer. */
    public static boolean eligible(Leg out, Leg in) {
        if (out.accountId() == in.accountId()) return false;
        if (!out.currency().equals(in.currency())) return false;
        // compareTo, not equals: 500.0 and 500.00 are the same money.
        if (out.amount().compareTo(in.amount().negate()) != 0) return false;
        return gap(out, in) <= WINDOW_DAYS;
    }

    private static int gap(Leg out, Leg in) {
        return (int) Math.abs(in.date().toEpochDay() - out.date().toEpochDay());
    }

    static int score(Leg out, Leg in, boolean ambiguous) {
        int points = GAP_POINTS[gap(out, in)];
        int hints = (hasHint(out.category(), OUT_HINTS) ? 1 : 0) + (hasHint(in.category(), IN_HINTS) ? 1 : 0);
        if (hints == 2) {
            points += HINT_BOTH_LEGS;
        } else if (hints == 1) {
            points += HINT_ONE_LEG;
        }
        // Paying a card bill moves money from a current account to one you owe on.
        if ("depository".equals(out.accountType()) && "credit".equals(in.accountType())) {
            points += CARD_PAYMENT_SHAPE;
        }
        if (ambiguous) {
            points -= AMBIGUITY_PENALTY;
        }
        return points;
    }

    private static boolean hasHint(String category, String[] hints) {
        if (category == null || category.isBlank()) return false;
        String upper = category.trim().toUpperCase(java.util.Locale.ROOT);
        for (String hint : hints) {
            if (upper.startsWith(hint)) return true;
        }
        return false;
    }

    static Confidence confidenceOf(int points) {
        if (points >= HIGH) return Confidence.HIGH;
        if (points >= MEDIUM) return Confidence.MEDIUM;
        return Confidence.LOW;
    }

    /** Every transfer we can see in these legs, ordered by outgoing then incoming id. */
    public static List<Pair> match(List<Leg> legs) {
        Map<String, List<Leg>> groups = new HashMap<>();
        for (Leg leg : legs) {
            // Equal and opposite amounts only, so legs of different sizes can never
            // meet and each (currency, amount) is a separate little problem.
            String key = leg.currency() + " " + leg.amount().abs().stripTrailingZeros().toPlainString();
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(leg);
        }

        List<Pair> pairs = new ArrayList<>();
        for (List<Leg> group : groups.values()) {
            List<Leg> outs = group.stream().filter(Leg::outgoing)
                    .sorted(Comparator.comparing(Leg::date).thenComparingLong(Leg::id)).toList();
            List<Leg> ins = group.stream().filter(leg -> !leg.outgoing())
                    .sorted(Comparator.comparing(Leg::date).thenComparingLong(Leg::id)).toList();
            if (outs.isEmpty() || ins.isEmpty()) continue;

            for (int[] chosen : matchGroup(outs, ins)) {
                Leg out = outs.get(chosen[0]);
                Leg in = ins.get(chosen[1]);
                boolean ambiguous = hasRival(out, in, outs, ins, chosen[0], chosen[1]);
                int points = score(out, in, ambiguous);
                Confidence confidence = confidenceOf(points);
                pairs.add(new Pair(out.id(), in.id(), gap(out, in), points, confidence,
                        ambiguous, confidence != Confidence.LOW && !ambiguous));
            }
        }
        pairs.sort(Comparator.comparingLong(Pair::outgoingId).thenComparingLong(Pair::incomingId));
        return List.copyOf(pairs);
    }

    /** Another leg that is just as close, so picking this pair over that one would be a coin toss. */
    private static boolean hasRival(Leg out, Leg in, List<Leg> outs, List<Leg> ins, int outIndex, int inIndex) {
        int gap = gap(out, in);
        for (int j = 0; j < ins.size(); j++) {
            if (j != inIndex && eligible(out, ins.get(j)) && gap(out, ins.get(j)) == gap) return true;
        }
        for (int i = 0; i < outs.size(); i++) {
            if (i != outIndex && eligible(outs.get(i), in) && gap(outs.get(i), in) == gap) return true;
        }
        return false;
    }

    /**
     * The best set of pairs for one group of equal amounts.
     *
     * <p>Legs further apart than the window share no candidate, so the group is first
     * split into pieces that can actually reach each other and each piece is solved on
     * its own. Without that, a £250 transfer made every month puts years of legs into
     * one search, and an exhaustive search over those does not finish.
     */
    private static List<int[]> matchGroup(List<Leg> outs, List<Leg> ins) {
        List<int[]> chosen = new ArrayList<>();
        for (int[][] part : components(outs, ins)) {
            List<Leg> partOuts = new ArrayList<>();
            List<Leg> partIns = new ArrayList<>();
            for (int i : part[0]) partOuts.add(outs.get(i));
            for (int j : part[1]) partIns.add(ins.get(j));
            for (int[] pair : bestMatching(partOuts, partIns)) {
                chosen.add(new int[]{part[0][pair[0]], part[1][pair[1]]});
            }
        }
        return chosen;
    }

    /** The pieces of one group whose legs could pair with each other, as index lists. */
    private static List<int[][]> components(List<Leg> outs, List<Leg> ins) {
        int size = outs.size() + ins.size();
        int[] parent = new int[size];
        for (int i = 0; i < size; i++) parent[i] = i;
        for (int i = 0; i < outs.size(); i++) {
            for (int j = 0; j < ins.size(); j++) {
                if (eligible(outs.get(i), ins.get(j))) {
                    union(parent, i, outs.size() + j);
                }
            }
        }
        Map<Integer, List<Integer>> outsByRoot = new java.util.LinkedHashMap<>();
        Map<Integer, List<Integer>> insByRoot = new java.util.LinkedHashMap<>();
        for (int i = 0; i < outs.size(); i++) {
            outsByRoot.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(i);
        }
        for (int j = 0; j < ins.size(); j++) {
            insByRoot.computeIfAbsent(find(parent, outs.size() + j), k -> new ArrayList<>()).add(j);
        }
        List<int[][]> parts = new ArrayList<>();
        for (Map.Entry<Integer, List<Integer>> entry : outsByRoot.entrySet()) {
            List<Integer> partIns = insByRoot.get(entry.getKey());
            if (partIns == null) continue; // outgoing legs with nothing to pair with
            parts.add(new int[][]{
                    entry.getValue().stream().mapToInt(Integer::intValue).toArray(),
                    partIns.stream().mapToInt(Integer::intValue).toArray()});
        }
        return parts;
    }

    private static int find(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    private static void union(int[] parent, int a, int b) {
        int rootA = find(parent, a);
        int rootB = find(parent, b);
        if (rootA != rootB) parent[rootA] = rootB;
    }

    /**
     * The best set of pairs for one piece: most pairs, then smallest total gap,
     * then smallest as a list of ids.
     */
    private static List<int[]> bestMatching(List<Leg> outs, List<Leg> ins) {
        if (outs.size() > EXACT_SEARCH_LIMIT || ins.size() > EXACT_SEARCH_LIMIT) {
            // A backstop that should never be reached in practice: a piece this big means
            // more than ten moves of the same amount inside four days.
            return closestFirst(outs, ins);
        }
        Search search = new Search(outs, ins);
        search.walk(0, 0L, new ArrayList<>());
        return search.best == null ? List.of() : search.best;
    }

    private static final class Search {
        private final List<Leg> outs;
        private final List<Leg> ins;
        private List<int[]> best;
        private long[] bestKey;

        Search(List<Leg> outs, List<Leg> ins) {
            this.outs = outs;
            this.ins = ins;
        }

        void walk(int i, long used, List<int[]> acc) {
            if (i == outs.size()) {
                consider(acc);
                return;
            }
            walk(i + 1, used, acc); // this outgoing leg stays unmatched
            for (int j = 0; j < ins.size(); j++) {
                long bit = 1L << j;
                if ((used & bit) == 0 && eligible(outs.get(i), ins.get(j))) {
                    acc.add(new int[]{i, j});
                    walk(i + 1, used | bit, acc);
                    acc.remove(acc.size() - 1);
                }
            }
        }

        private void consider(List<int[]> candidate) {
            long[] key = keyOf(candidate);
            if (bestKey == null || compare(key, bestKey) < 0) {
                bestKey = key;
                best = new ArrayList<>();
                for (int[] pair : candidate) best.add(new int[]{pair[0], pair[1]});
                best.sort(Comparator.<int[]>comparingLong(p -> outs.get(p[0]).id())
                        .thenComparingLong(p -> ins.get(p[1]).id()));
            }
        }

        /** Fewer pairs is worse, then a bigger gap, then the ids read larger. */
        private long[] keyOf(List<int[]> candidate) {
            long totalGap = 0;
            List<long[]> ids = new ArrayList<>();
            for (int[] pair : candidate) {
                totalGap += gap(outs.get(pair[0]), ins.get(pair[1]));
                ids.add(new long[]{outs.get(pair[0]).id(), ins.get(pair[1]).id()});
            }
            ids.sort(Comparator.<long[]>comparingLong(p -> p[0]).thenComparingLong(p -> p[1]));
            long[] key = new long[2 + ids.size() * 2];
            key[0] = -candidate.size();
            key[1] = totalGap;
            for (int k = 0; k < ids.size(); k++) {
                key[2 + k * 2] = ids.get(k)[0];
                key[3 + k * 2] = ids.get(k)[1];
            }
            return key;
        }

        private static int compare(long[] a, long[] b) {
            for (int i = 0; i < Math.min(a.length, b.length); i++) {
                if (a[i] != b[i]) return Long.compare(a[i], b[i]);
            }
            return Integer.compare(a.length, b.length);
        }
    }

    /** Fallback for an improbably large group: take the closest pairs first. */
    private static List<int[]> closestFirst(List<Leg> outs, List<Leg> ins) {
        record Candidate(int out, int in, int gap, long outId, long inId) {
        }
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < outs.size(); i++) {
            for (int j = 0; j < ins.size(); j++) {
                if (eligible(outs.get(i), ins.get(j))) {
                    candidates.add(new Candidate(i, j, gap(outs.get(i), ins.get(j)),
                            outs.get(i).id(), ins.get(j).id()));
                }
            }
        }
        candidates.sort(Comparator.comparingInt(Candidate::gap)
                .thenComparingLong(Candidate::outId).thenComparingLong(Candidate::inId));
        boolean[] outUsed = new boolean[outs.size()];
        boolean[] inUsed = new boolean[ins.size()];
        List<int[]> chosen = new ArrayList<>();
        for (Candidate c : candidates) {
            if (!outUsed[c.out()] && !inUsed[c.in()]) {
                outUsed[c.out()] = true;
                inUsed[c.in()] = true;
                chosen.add(new int[]{c.out(), c.in()});
            }
        }
        return chosen;
    }
}
