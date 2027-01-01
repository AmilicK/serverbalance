# -*- coding: utf-8 -*-
"""Генератор stonecutter-рецептов «Стационарной пилы» из ванильных рецептов верстака.

Сканирует data/minecraft/recipe, находит crafting-рецепты результатов со суффиксами
_stairs/_fence/_fence_gate/_button/_pressure_plate (кроме weighted-плит) и создаёт
эквивалентные type=minecraft:stonecutting рецепты в data/serverbalance/recipe/stonecutting.

Йилды (решение пользователя): забор x3, кнопка x6, нажимная плита x4, калитка x1,
ступенька x1 (стандарт камнереза). Ingredient: для деревяшек — доски соответствующей
породы, для ступеней/камня — исходный ingredient рецепта (без палок).
Дубликаты (когда ваниль уже имеет stonecutting-вариант с тем же ingredient+result) — пропускаются.
"""
import json, os, sys

R = r'D:\mcmods\mc-src\data\minecraft\recipe'
OUT = r'D:\mcmods\serverbalance\src\main\resources\data\serverbalance\recipe\stonecutting'
os.makedirs(OUT, exist_ok=True)

SUFFIX_COUNT = {'_stairs': 1, '_slab': 2, '_wall_sign': 1, '_sign': 1,
                '_fence': 3, '_fence_gate': 1, '_button': 6, '_pressure_plate': 4, '_door': 2}
# Двери, которые остаются в верстаке как в ванили (не переносятся в камнерез и не банятся).
VANILLA_KEEP = {'iron_door', 'copper_door'}
WEIGHTED = {'light_weighted_pressure_plate', 'heavy_weighted_pressure_plate'}
WOOD = {'acacia', 'bamboo', 'birch', 'cherry', 'crimson', 'dark_oak', 'jungle',
        'mangrove', 'oak', 'pale_oak', 'poplar', 'spruce', 'warped'}
CRAFT_TYPES = {'minecraft:crafting_shaped', 'minecraft:crafting_shapeless'}
STICK = 'minecraft:stick'


def ing_of(data):
    """Основной ingredient рецепта (без палок, если возможно)."""
    cand = []
    if isinstance(data.get('key'), dict):
        for k in ('#', 'W'):
            if k in data['key']:
                cand.append(data['key'][k])
        for v in data['key'].values():
            if v not in cand:
                cand.append(v)
    if isinstance(data.get('ingredients'), list):
        cand.extend(data['ingredients'])
    for c in cand:
        if c != STICK:
            return c
    return cand[0] if cand else None


def main():
    # чистый пересбор: удаляем предыдущие генераты
    for old in os.listdir(OUT):
        if old.endswith('.json'):
            os.remove(os.path.join(OUT, old))
    used_names = set()
    existing_sc = set()
    files = sorted(f for f in os.listdir(R) if f.endswith('.json'))
    parsed = {}
    for fn in files:
        try:
            with open(os.path.join(R, fn), encoding='utf-8') as fh:
                data = json.load(fh)
        except Exception as e:
            print('PARSE FAIL', fn, e)
            continue
        parsed[fn] = data
        if data.get('type') == 'minecraft:stonecutting':
            res = data.get('result') or {}
            existing_sc.add((json.dumps(data.get('ingredient'), sort_keys=True), res.get('id')))

    banned, generated, skipped = [], [], []
    for fn, data in parsed.items():
        t = data.get('type')
        if t not in CRAFT_TYPES:
            continue
        res = data.get('result') or {}
        rid = res.get('id', '')
        if not isinstance(rid, str) or not rid.startswith('minecraft:'):
            continue
        path = rid.split(':', 1)[1]
        if path in WEIGHTED or path in VANILLA_KEEP:
            continue

        suf = next((s for s in SUFFIX_COUNT if path.endswith(s)), None)
        if not suf:
            continue
        # Конверсионные рецепты (ступеньки+медовые соты → варёные ступеньки и т.п.)
        # не переносим: у них вспомогательный ingredient с суффиксом цели.
        ings_flat = []

        def collect(x):
            if isinstance(x, str):
                ings_flat.append(x)
            elif isinstance(x, list):
                for i in x:
                    collect(i)

        key = data.get('key')
        if isinstance(key, dict):
            for v in key.values():
                collect(v)
        collect(data.get('ingredients', []))
        if any(s.endswith(tuple(SUFFIX_COUNT)) for s in ings_flat):
            print('CONVERSION skip (остаётся в верстаке):', fn, '->', rid)
            continue
        key_id = fn[:-5]
        family = path[:-len(suf)]
        if suf == '_stairs':
            ing = ing_of(data)
        elif family in WOOD:
            ing = 'minecraft:%s_planks' % family
        else:
            ing = ing_of(data)
        if ing is None:
            print('SKIP no ingredient:', fn)
            continue
        count = SUFFIX_COUNT[suf]
        if (json.dumps(ing, sort_keys=True), rid) in existing_sc:
            skipped.append((key_id, rid))
            banned.append((key_id, rid))  # ванильный stonecutting уже покрывает — банить безопасно
            continue
        if fn in used_names:
            print('COLLISION skip:', fn, rid)
            continue
        used_names.add(fn)
        out = {'type': 'minecraft:stonecutting', 'ingredient': ing, 'result': {'id': rid}}
        if count > 1:
            out['result']['count'] = count
        with open(os.path.join(OUT, fn), 'w', encoding='utf-8') as fh:
            json.dump(out, fh, indent=2, ensure_ascii=False)
            fh.write('\n')
        banned.append((key_id, rid))  # альтернатива на камнерезе создана
        generated.append((key_id, rid, count, json.dumps(ing, ensure_ascii=False)))

    # Компостер: только на пиле — из 1 блока любых досок (тег #minecraft:planks).
    composter_json = {'type': 'minecraft:stonecutting', 'ingredient': '#minecraft:planks',
                      'result': {'id': 'minecraft:composter'}}
    with open(os.path.join(OUT, 'composter.json'), 'w', encoding='utf-8') as fh:
        json.dump(composter_json, fh, indent=2, ensure_ascii=False)
        fh.write('\n')
    banned.append(('composter', 'minecraft:composter'))
    generated.append(('composter', 'minecraft:composter', 1, '#minecraft:planks'))

    print('=== BANNED FROM CRAFTING TABLE (%d) ===' % len(banned))
    for k, r in banned:
        print('  -', k)
    print('=== GENERATED STONECUTTING (%d) ===' % len(generated))
    for k, r, c, i in generated:
        print('  + %s x%d <- %s' % (r, c, i))
    print('=== SKIPPED: vanilla stonecutting already exists (%d) ===' % len(skipped))
    for k, r in skipped:
        print('  =', r)

    # Точный список банов для RecipeMapMixin (ключи рецептов в верстаке)
    ban_path = r'D:\mcmods\serverbalance\src\main\resources\assets\serverbalance\banned_crafting_recipes.json'
    keys = sorted({'minecraft:' + k for k, r in banned})
    with open(ban_path, 'w', encoding='utf-8') as fh:
        json.dump(keys, fh, indent=2, ensure_ascii=False)
        fh.write('\n')
    print('=== BAN LIST written (%d keys) -> %s ===' % (len(keys), ban_path))
    java_path = os.path.join(os.path.dirname(__file__), 'src/main/java/com/serverbalance/SawRecipeBans.java')
    with open(java_path, 'w', encoding='utf-8') as fh:
        fh.write('package com.serverbalance;\n\n/** Generated from assets/serverbalance/banned_crafting_recipes.json. */\npublic final class SawRecipeBans {\n    private SawRecipeBans() {}\n    public static final String[] IDS = {\n')
        for key in keys:
            fh.write('        ' + json.dumps(key) + ',\n')
        fh.write('    };\n}\n')


if __name__ == '__main__':
    main()