// SPDX-License-Identifier: GPL-3.0-or-later
package dev.idroid.panel;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Memory-only correspondence between new one-shot alarms in a live session. */
final class AlarmPair {
    static final int ADD = 1, EDIT = 2, REMOVE = 3;
    static final class Row {
        final UUID id;
        final long value;
        final double modified;

        Row(UUID id, long value, double modified) {
            this.id = id;
            this.value = value;
            this.modified = modified;
        }

        boolean same(Row r) {
            return r != null && id.equals(r.id) && value == r.value && modified == r.modified;
        }
    }

    static final class Change {
        final boolean toWatch;
        final int op;
        final Row before, desired;

        Change(boolean toWatch, int op, Row before, Row desired) {
            this.toWatch = toWatch;
            this.op = op;
            this.before = before;
            this.desired = desired;
        }
    }

    private Map<UUID, Row> phone, watch;
    private final Map<UUID, UUID> pairs = new HashMap<>();

    // A session ends on concurrent writes, a missed update or a failed
    // readback. Never infer identity from a matching hour and minute.
    Change next(Map<UUID, Row> p, Map<UUID, Row> w) {
        Map<UUID, Row> oldP = phone, oldW = watch;
        phone = p;
        watch = w;
        if (oldP == null) return null;
        boolean fromPhone = !same(oldP, p);
        boolean fromWatch = !same(oldW, w);
        if (fromPhone == fromWatch) {
            if (fromPhone) pairs.clear();
            return null;
        }
        Map<UUID, Row> src = fromPhone ? p : w, prev = fromPhone ? oldP : oldW;
        Map<UUID, Row> dst = fromPhone ? w : p;
        Row changed = difference(prev, src);
        if (changed == null) {
            pairs.clear();
            return null;
        }
        Row old = prev.get(changed.id), desired = src.get(changed.id);
        UUID peer = null;
        if (fromPhone) peer = pairs.get(changed.id);
        else for (Map.Entry<UUID, UUID> e : pairs.entrySet())
            if (e.getValue().equals(changed.id)) peer = e.getKey();
        Row before = dst.get(peer);
        if (old != null && before == null) return null;
        if (peer != null) pairs.remove(fromPhone ? changed.id : peer);
        if (changed.value == 0 || (old != null && old.value != before.value)) return null;
        if (desired != null) {
            for (Row r : dst.values())
                if (r != before && Math.abs(r.value) == Math.abs(desired.value)) return null;
            if (old != null && old.value == desired.value) {
                link(fromPhone, desired.id, before.id);
                return null;
            }
        }
        return new Change(fromPhone, old == null ? ADD : desired == null ? REMOVE : EDIT, before, desired);
    }

    private void link(boolean toWatch, UUID source, UUID target) {
        pairs.put(toWatch ? source : target, toWatch ? target : source);
    }

    boolean confirm(Change c, Map<UUID, Row> result) {
        Map<UUID, Row> prior = c.toWatch ? watch : phone;
        Row changed = difference(prior, result);
        if (changed == null) return false;
        if (c.op == REMOVE) {
            if (result.containsKey(c.before.id) || !c.before.same(changed)) return false;
        } else {
            if (changed.value != c.desired.value || !result.containsKey(changed.id)
                    || (c.op == ADD ? prior.containsKey(changed.id) : !changed.id.equals(c.before.id)))
                return false;
            link(c.toWatch, c.desired.id, changed.id);
        }
        if (c.toWatch) watch = result;
        else phone = result;
        return true;
    }

    static boolean same(Map<UUID, Row> a, Map<UUID, Row> b) {
        if (a.size() != b.size()) return false;
        for (Row r : a.values()) if (!r.same(b.get(r.id))) return false;
        return true;
    }

    private static Row difference(Map<UUID, Row> a, Map<UUID, Row> b) {
        Row result = null;
        for (Row r : b.values()) {
            if (r.same(a.get(r.id))) continue;
            if (result != null) return null;
            result = r;
        }
        for (Row r : a.values()) {
            if (b.containsKey(r.id)) continue;
            if (result != null) return null;
            result = r;
        }
        return result;
    }
}
