// SPDX-License-Identifier: GPL-3.0-or-later
package dev.idroid.panel;

import dev.idroid.panel.AlarmPair.Change;
import dev.idroid.panel.AlarmPair.Row;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class AlarmPairTest {
    private static final Row PHONE = row(1, 421), WATCH = row(2, 421);

    private static Row row(int id, long value) {
        return new Row(new UUID(0, id), value, 1);
    }

    private static Map<UUID, Row> list(Row... rows) {
        Map<UUID, Row> map = new HashMap<>();
        for (Row r : rows) map.put(r.id, r);
        return map;
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    private static AlarmPair linked() {
        AlarmPair pair = new AlarmPair();
        check(pair.next(list(), list()) == null);
        Change add = pair.next(list(PHONE), list());
        check(add.toWatch && add.op == AlarmPair.ADD && pair.confirm(add, list(WATCH)));
        check(pair.next(list(PHONE), list(WATCH)) == null);
        return pair;
    }

    public static void main(String[] args) {
        AlarmPair pair = linked();
        Row p = row(1, -421), w = row(2, -421);
        Change edit = pair.next(list(PHONE), list(w));
        check(!edit.toWatch && edit.op == AlarmPair.EDIT && pair.confirm(edit, list(p)));
        edit = pair.next(list(row(1, 480)), list(w));
        check(edit.toWatch && pair.confirm(edit, list(row(2, 480))));
        Change remove = pair.next(list(), list(row(2, 480)));
        check(remove.op == AlarmPair.REMOVE && pair.confirm(remove, list()));
        Change add = pair.next(list(), list(WATCH));
        check(!add.toWatch && pair.confirm(add, list(PHONE)));
        remove = pair.next(list(PHONE), list());
        check(!remove.toWatch && pair.confirm(remove, list()));

        pair = new AlarmPair();
        check(pair.next(list(PHONE), list(WATCH)) == null);
        check(pair.next(list(p), list(WATCH)) == null); // pre-existing
        check(pair.next(list(p), list()) == null);
        check(pair.next(list(p), list(WATCH)) == null); // same minute
        check(pair.next(list(p), list(WATCH, row(3, 0))) == null);
        pair = linked();
        check(pair.next(list(p), list(row(2, 123))) == null); // conflict
        check(pair.next(list(), list(row(2, 123))) == null);
        pair = linked();
        check(pair.next(list(row(1, 0)), list(WATCH)) == null); // fired or excluded
        check(pair.next(list(), list(WATCH)) == null);
        check(linked().next(list(row(3, 421)), list(WATCH)) == null);
        pair = linked();
        edit = pair.next(list(p), list(WATCH));
        check(!pair.confirm(edit, list(row(4, -421))));
        check(!pair.confirm(edit, list(WATCH)));
        check(!pair.confirm(edit, list(w, row(4, 120))));
        pair = linked();
        Row p2 = row(3, 580), w2 = row(4, 580);
        add = pair.next(list(PHONE, p2), list(WATCH));
        check(pair.confirm(add, list(WATCH, w2)));
        remove = pair.next(list(PHONE, p2), list(w2));
        check(remove.before.id.equals(PHONE.id) && pair.confirm(remove, list(p2)));
        edit = pair.next(list(row(3, -580)), list(w2));
        check(edit.before.id.equals(w2.id) && pair.confirm(edit, list(row(4, -580))));
        pair = new AlarmPair(); // reconnect discards both mappings
        check(pair.next(list(PHONE, p2), list(WATCH, w2)) == null);
        check(pair.next(list(PHONE), list(WATCH, w2)) == null);
        check(pair.next(list(), list(WATCH, w2)) == null);
        System.out.println("AlarmPairTest passed");
    }
}
