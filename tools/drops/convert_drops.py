#!/usr/bin/env python3
# Credits: NagasakiGG
"""Build the Cosmic-based monster drops for MapleStory Classic World.

The result is only the base of sql/monsterdrop.sql, which is maintained by hand and has more rows: compare it, never
overwrite that file with it.

Sources:
  * Drop rates: the open-source Cosmic v83 server (https://github.com/P0nk/Cosmic, AGPL-3.0),
    src/main/resources/db/data/152-drop-data.sql and wz/String.wz/{Mob,Etc,Consume,Ins,Eqp}.img.xml.
  * Classic names and items: the server's WZ XML export (read only).

Classic World reuses IDs with other meanings (Classic 4000000 is "Jr. Sentinel Shellpiece", v83 4000000
is "Blue Snail Shell"), so nothing is matched by ID:
  * monsters by English name (every v83 monster with that name; the highest chance per item wins),
  * items by English name, and only items the Classic client has (Item.wz / Character.wz),
  * v83 quest rows are dropped (v83 quest IDs mean other quests),
  * meso rows (itemid 0) are kept as MoopleDEV meso drops (monsters without a v83 match get none).
Quest drops come from Classic Quest.wz instead: a completion check that needs an ETC quest item, in a quest
that also counts kills of monsters, becomes a quest drop of the monster whose name (without a leading
"Tutorial") starts the item name ("Jr. Sentinel" -> "Jr. Sentinel Shellpiece"), or of the only counted
monster when no name fits. Its chance is the v83 chance of the same-named item at
the same-named monster, else 600000 (MoopleDEV's common ETC rate). The Dark Marbles of the 2nd job tests
are listed in JOB_TEST_MARBLES.

Usage: python tools/drops/convert_drops.py --cosmic path/to/Cosmic [--wz data/classic-xml]
       [--output build/monsterdrop-cosmic.sql] [--report FILE]
"""
import argparse
import os
import re
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict

QUEST_DEFAULT_CHANCE = 600000
# The 2nd job tests: the monsters of each hidden map (Map.wz 80001000-80001300) and the Dark Marble of its quest. Quest.wz
# counts no kills there, and four items share the name, so neither rule above finds them.
JOB_TEST_MARBLES = {(20202, 4031021): (800010, 800011), (20102, 4031019): (800012, 800013),
                    (20302, 4031023): (800014, 800015), (20002, 4031017): (800016, 800017)}
JOB_TEST_CHANCE = 700000  # v83 chance of the Dark Marble (4031013) at all eight monsters
ROW = re.compile(r'\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*\)')


def norm(name):
    return ' '.join(name.strip().lower().split())


def names(path, nested=False):
    """id -> name from a String.wz image (Eqp.img nests categories)."""
    result = {}
    root = ET.parse(path).getroot()
    for node in root.iter('imgdir'):
        if not node.get('name', '').isdigit():
            continue
        for child in node:
            if child.tag == 'string' and child.get('name') == 'name':
                result[int(node.get('name'))] = child.get('value', '')
    return result


def item_names(string_dir):
    result = {}
    for image in ('Etc.img.xml', 'Consume.img.xml', 'Ins.img.xml', 'Eqp.img.xml'):
        path = os.path.join(string_dir, image)
        if os.path.isfile(path):
            result.update(names(path))
    return result


def classic_items(wz):
    """Item IDs the Classic client really has: Item.wz Consume/Install/Etc entries and Character.wz files."""
    have = set()
    for directory in ('Consume', 'Install', 'Etc'):
        base = os.path.join(wz, 'Item.wz', directory)
        if not os.path.isdir(base):
            continue
        for file in os.listdir(base):
            if not file.endswith('.img.xml'):
                continue
            root = ET.parse(os.path.join(base, file)).getroot()
            for child in root:
                if child.tag == 'imgdir' and child.get('name', '').isdigit():
                    have.add(int(child.get('name')))
    character = os.path.join(wz, 'Character.wz')
    for dirpath, _, files in os.walk(character):
        for file in files:
            stem = file.split('.')[0]
            if file.endswith('.img.xml') and stem.isdigit() and 1000000 <= int(stem) < 2000000:
                have.add(int(stem))
    return have


def quest_items(wz):
    """ETC quest items (info/quest=1) of Item.wz Etc."""
    quest = set()
    base = os.path.join(wz, 'Item.wz', 'Etc')
    for file in os.listdir(base):
        if not file.endswith('.img.xml'):
            continue
        for item in ET.parse(os.path.join(base, file)).getroot():
            info = item.find("imgdir[@name='info']")
            if info is not None and any(c.get('name') == 'quest' and c.get('value') == '1' for c in info):
                quest.add(int(item.get('name')))
    return quest


def quest_pairs(wz):
    """(quest, item, monsters) for completion checks that need an item and count kills."""
    result = []
    base = os.path.join(wz, 'Quest.wz', 'QuestData')
    for file in sorted(os.listdir(base)):
        root = ET.parse(os.path.join(base, file)).getroot()
        quest = int(root.get('name').split('.')[0])
        check = root.find("imgdir[@name='Check']/imgdir[@name='1']")
        if check is None:
            continue
        items = [int(i.find("int[@name='id']").get('value')) for i in check.findall("imgdir[@name='item']/imgdir") if i.find("int[@name='id']") is not None]
        mobs = [int(m.find("int[@name='id']").get('value')) for m in check.findall("imgdir[@name='mob']/imgdir") if m.find("int[@name='id']") is not None]
        for item in items:
            result.append((quest, item, mobs))
    return result


def mob_info(wz):
    """Classic monster -> (level, exp, linked monster) from Mob.wz info."""
    result = {}
    base = os.path.join(wz, 'Mob.wz')
    for file in os.listdir(base):
        stem = file.split('.')[0]
        if not file.endswith('.img.xml') or not stem.isdigit():
            continue
        info = ET.parse(os.path.join(base, file)).getroot().find("imgdir[@name='info']")
        if info is None:
            continue
        values = {c.get('name'): c.get('value') for c in info if c.get('value') is not None}
        def number(key):
            try:
                return int(values.get(key, '0'))
            except ValueError:
                return 0
        link = values.get('link')
        result[int(stem)] = (number('level'), number('exp'), int(link) if link and link.isdigit() else None)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--cosmic', required=True)
    parser.add_argument('--wz', default='data/classic-xml')
    parser.add_argument('--output', default='build/monsterdrop-cosmic.sql')
    parser.add_argument('--report')
    args = parser.parse_args()

    v83_mobs = names(os.path.join(args.cosmic, 'wz', 'String.wz', 'Mob.img.xml'))
    v83_items = item_names(os.path.join(args.cosmic, 'wz', 'String.wz'))
    classic_mobs = names(os.path.join(args.wz, 'String.wz', 'Mob.img.xml'))
    classic_item_names = item_names(os.path.join(args.wz, 'String.wz'))
    have = classic_items(args.wz)
    quest_flag = quest_items(args.wz)

    v83_by_name = defaultdict(list)
    for mob, name in v83_mobs.items():
        v83_by_name[norm(name)].append(mob)
    classic_item_by_name = defaultdict(list)
    for item, name in classic_item_names.items():
        if item in have:
            classic_item_by_name[norm(name)].append(item)

    pairs = quest_pairs(args.wz)
    quest_of = defaultdict(list)
    for quest, item, _ in pairs:
        if quest not in quest_of[item]:
            quest_of[item].append(quest)

    rows = defaultdict(list)
    with open(os.path.join(args.cosmic, 'src', 'main', 'resources', 'db', 'data', '152-drop-data.sql'), encoding='utf-8') as source:
        for match in ROW.finditer(source.read()):
            rows[int(match.group(1))].append(tuple(int(v) for v in match.groups()[1:]))

    stats = defaultdict(int)
    matched, unmatched = {}, []
    out = {}  # (classic mob, classic item, questid) -> (min, max, chance)
    v83_chance = {}  # (classic mob, classic item) -> chance from v83
    for mob, name in sorted(classic_mobs.items()):
        sources = v83_by_name.get(norm(name), [])
        if not sources:
            unmatched.append((mob, name))
            continue
        matched[mob] = sources
        for source in sources:
            for item, low, high, quest, chance in rows.get(source, []):
                stats['v83 rows of matched monsters'] += 1
                if item == 0:
                    # MoopleDEV meso drop: minimum..maximum mesos; the monster keeps the widest range.
                    stats['meso rows'] += 1
                    key = (mob, 0, 0)
                    if key in out:
                        old = out[key]
                        out[key] = (min(old[0], low), max(old[1], high), max(old[2], chance))
                    else:
                        out[key] = (low, high, chance)
                    continue
                if quest != 0:
                    stats['skipped: v83 quest row'] += 1
                    continue
                targets = classic_item_by_name.get(norm(v83_items.get(item, '')), [])
                if len(targets) != 1:
                    stats['skipped: item not in Classic (by name)' if not targets else 'skipped: item name ambiguous in Classic'] += 1
                    continue
                needing = quest_of.get(targets[0], [])
                quest_id = needing[0] if targets[0] in quest_flag and len(needing) == 1 else 0
                if quest_id:
                    stats['tagged: quest item -> Classic quest'] += 1
                key = (mob, targets[0], quest_id)
                v83_chance[(mob, targets[0])] = max(chance, v83_chance.get((mob, targets[0]), 0))
                if key in out:
                    stats['merged: duplicate monster/item'] += 1
                    old = out[key]
                    out[key] = (min(old[0], low), max(old[1], high), max(old[2], chance))
                else:
                    out[key] = (low, high, chance)

    quest_rows = []
    for quest, item, mobs in pairs:
        if item not in quest_flag or item not in have:
            continue
        item_name = norm(classic_item_names.get(item, ''))
        def base(m):
            name = norm(classic_mobs.get(m, ''))
            return name[len('tutorial '):] if name.startswith('tutorial ') else name
        droppers = [m for m in mobs if base(m) and item_name.startswith(base(m))]
        if not droppers and len(mobs) == 1 and mobs[0] in classic_mobs:
            droppers = mobs
        for mob in droppers:
            chance = v83_chance.get((mob, item), QUEST_DEFAULT_CHANCE)
            out.pop((mob, item, 0), None)
            if (mob, item, quest) not in out:
                out[(mob, item, quest)] = (1, 1, chance)
            quest_rows.append((quest, mob, item, chance))

    for (quest, item), mobs in JOB_TEST_MARBLES.items():
        for mob in mobs:
            out[(mob, item, quest)] = (1, 1, JOB_TEST_CHANCE)
            quest_rows.append((quest, mob, item, JOB_TEST_CHANCE))

    # Monsters still without any drop (no v83 name match, no quest drop) get what the Classic data says about
    # them (decided 2026-11-25 for the new monsters of the 18.11 export):
    #  * ETC items whose name starts with the monster's name ("Aqumander" -> "Aqumander Tail"), at MoopleDEV's
    #    common ETC rate. A linked monster (Mob.wz info/link) also uses the name of the monster it links to.
    #  * The meso drop of the matched monsters of the same level: median minimum, maximum and chance;
    #    the nearest level when no monster of that level has one.
    # Monsters that give no EXP (training dummies) get nothing.
    info = mob_info(args.wz)
    with_drops = {mob for (mob, item, quest) in out}
    etc_by_prefix = sorted(((norm(n), i) for i, n in classic_item_names.items()
                            if i in have and 4000000 <= i < 5000000 and n.strip()), key=lambda e: e[1])
    meso_by_level = defaultdict(list)
    for (mob, item, quest), value in out.items():
        if item == 0 and mob in info and info[mob][0] > 0:
            meso_by_level[info[mob][0]].append(value)
    def median(values):
        values = sorted(values)
        return values[len(values) // 2]
    fallback_rows = []
    for mob, name in sorted(classic_mobs.items()):
        level, exp, link = info.get(mob, (0, 0, None))
        if mob in with_drops or exp <= 0 or level <= 0:
            continue
        stems = {norm(name)}
        if link is not None and classic_mobs.get(link):
            stems.add(norm(classic_mobs[link]))
        for item_name, item in etc_by_prefix:
            if any(item_name.startswith(stem + ' ') for stem in stems if stem):
                out[(mob, item, 0)] = (1, 1, QUEST_DEFAULT_CHANCE)
                fallback_rows.append((mob, item))
        levels = sorted(meso_by_level, key=lambda l: (abs(l - level), l))
        if levels:
            same = meso_by_level[levels[0]]
            out[(mob, 0, 0)] = (median(v[0] for v in same), median(v[1] for v in same), median(v[2] for v in same))
            fallback_rows.append((mob, 0))

    lines = [
        '-- Generated by tools/drops/convert_drops.py; Classic adaptation: NagasakiGG.',
        '-- Drop rates: Cosmic v83 (https://github.com/P0nk/Cosmic), AGPL-3.0, 152-drop-data.sql.',
        '-- Monsters and items matched by English name against the Classic WZ; only items the Classic client has.',
        '-- v83 quest rows are not used; quest drops come from Classic Quest.wz. itemid 0 rows are meso drops.',
        'START TRANSACTION;',
        'DELETE FROM drop_data;',
    ]
    values = ['(%d,%d,%d,%d,%d,%d)' % (mob, item, low, high, quest, chance)
              for (mob, item, quest), (low, high, chance) in sorted(out.items())]
    for i in range(0, len(values), 200):
        lines.append('INSERT INTO drop_data (dropperid,itemid,minimum_quantity,maximum_quantity,questid,chance) VALUES\n  '
                     + ',\n  '.join(values[i:i + 200]) + ';')
    lines.append('COMMIT;')
    os.makedirs(os.path.dirname(os.path.abspath(args.output)), exist_ok=True)
    with open(args.output, 'w', encoding='utf-8', newline='\n') as target:
        target.write('\n'.join(lines) + '\n')

    meso_mobs = sum(1 for (mob, item, quest) in out if item == 0)
    report = ['Classic monsters: %d, matched: %d, unmatched: %d, with meso drops: %d' % (len(classic_mobs), len(matched), len(unmatched), meso_mobs),
              'Rows written: %d (of which quest drops: %d)' % (len(out), len(quest_rows))]
    report += ['%s: %d' % kv for kv in sorted(stats.items())]
    report.append('Quest drops: ' + ', '.join('quest %d mob %d (%s) item %d chance %d' % (q, m, classic_mobs[m], i, c) for q, m, i, c in quest_rows))
    report.append('Unmatched: ' + ', '.join('%d %s' % u for u in unmatched))
    report.append('Classic-data drops of monsters without any other drop: ' + ', '.join(
        '%d (%s) %s' % (m, classic_mobs[m], 'meso' if i == 0 else 'item %d' % i) for m, i in fallback_rows))
    text = '\n'.join(report) + '\n'
    if args.report:
        with open(args.report, 'w', encoding='utf-8') as file:
            file.write(text)
    sys.stdout.write(text)


if __name__ == '__main__':
    main()
