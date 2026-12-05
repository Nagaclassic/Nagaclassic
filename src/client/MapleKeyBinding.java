/*
This file is part of the OdinMS Maple Story Server
Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
Matthias Butz <matze@odinms.de>
Jan Christian Meyer <vimes@odinms.de>

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as
published by the Free Software Foundation version 3 as published by
the Free Software Foundation. You may not use, modify or distribute
this program under any other version of the GNU Affero General Public
License.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License
along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package client;

/**
 * One function key: the type (1 skill, 2 item, 4 menu, 5 basic action, 6 emotion; 0 empty) and its action.
 * NagaClassic: the client keeps four key presets of {@link #KEY_COUNT} keys each (analysis/keymap/README.md).
 */
public class MapleKeyBinding {

    public static final int KEY_COUNT = 89;
    public static final int PRESET_COUNT = 4;
    public static final int TYPE_SKILL = 1;

    // Client default layout (18.11 0x32A7350, 06.11 0x336BE90); every key not listed is empty.
    private static final int[] DEFAULT_KEY = {1, 9, 10, 11, 16, 17, 18, 23, 24, 25, 26, 27, 29, 31, 35, 37, 38, 39, 40, 43, 44, 45, 50, 51, 56, 57, 59, 60, 61, 62, 63, 64, 65, 67, 68, 70, 72, 75, 77, 80, 87};
    private static final int[] DEFAULT_TYPE = {4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 5, 4, 4, 4, 4, 4, 4, 4, 5, 5, 4, 4, 5, 5, 6, 6, 6, 6, 6, 6, 6, 4, 4, 4, 5, 5, 5, 5, 4};
    private static final int[] DEFAULT_ACTION = {46, 13, 12, 10, 8, 5, 0, 1, 4, 19, 6, 15, 52, 2, 11, 3, 55, 58, 16, 9, 50, 51, 7, 45, 53, 54, 100, 101, 102, 103, 104, 105, 106, 22, 14, 47, 302, 300, 301, 303, 48};
    private static final MapleKeyBinding EMPTY = new MapleKeyBinding(0, 0);
    private static final MapleKeyBinding[] DEFAULTS = new MapleKeyBinding[KEY_COUNT];

    static {
        java.util.Arrays.fill(DEFAULTS, EMPTY);
        for (int i = 0; i < DEFAULT_KEY.length; i++) {
            DEFAULTS[DEFAULT_KEY[i]] = new MapleKeyBinding(DEFAULT_TYPE[i], DEFAULT_ACTION[i]);
        }
    }

    private final int type, action;

    public MapleKeyBinding(int type, int action) {
        this.type = type;
        this.action = action;
    }

    public int getType() {
        return type;
    }

    public int getAction() {
        return action;
    }

    /** The binding the client starts every preset with. */
    public static MapleKeyBinding getDefault(int key) {
        return DEFAULTS[key];
    }

    public boolean isDefault(int key) {
        MapleKeyBinding initial = DEFAULTS[key];
        return initial.type == type && initial.action == action;
    }
}
