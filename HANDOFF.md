# HANDOFF — Server Balance (Minecraft 26.4.1 / NeoForge)

Дата: 2026-12-25 · Проект: `D:\mcmods\serverbalance`
Новый чат начинать так: «Прочитай D:\mcmods\serverbalance\HANDOFF.md и продолжай».

## Что делаем и зачем
Серверный баланс-мод **Server Balance** (`serverbalance`) для MC 26.4.1 / NeoForge 26.4.1.x (Java 25).
Возвращает «наказания» и ограничения, убирает абузы; всё настраивает админ через `/sbalance` и `serverbalance.json`.
13 модулей: respawn, death_wear, totem, shield, sleep, elytra, alchemy, bosses, drops, mending, beacon, nether, liminal.
Полное описание механик — `MOD_DESCRIPTION_RU.txt`. **Правило: обновлять его после каждого изменения.**

## Последняя сессия (24 дек) — сделано
- **Лиминальное измерение «Изнаначало»**: свой `LiminalDecorFeature` (столбы 6–18 блоков, каждый 4-й — 2×2; лабиринты DFS-генерации, стены 3 блока, вписаны в чанк 16×16).
  Грабля: flat-генератор **пропускает стадию SURFACE_STRUCTURES** — фичу перенесли в VEGETAL_DECORATION (индекс 9), `features: true`.
- **Галлюцинации**: скрытый эффект-маркер `serverbalance:hallucination` + клиентский `HallucinationOverlay` (виньетка, глитч-полосы, вспышки, тёмные силуэты с глазами).
- **Эхо/дисторшн звуков**: задержка 0.4–1.4 с, искажённая высота (AMBIENT_CAVE, WARDEN_HEARTBEAT, PLAYER_BREATH, PORTAL_AMBIENT).
- Настройка `liminal visuals` (`/sbalance set liminal visuals false` — выключить оверлей).
- В игре проверено: лабиринт = 196 блоков в чанке, столбы = 70 блоков; тестовые блоки восстановлены.
- Разгребан упавший субагент: удалён мусор в `data/` (выдуманный формат), паливший цикл.

## Решения (важные, не переспрашивать)
- Алхимия: масла = **зачарования** (огненное/ядовитое/морозное; морозное+огненное НЕ стакаются). Токсичность = эффект до 100 ур., спад 1 ур./сек, передоз при 100.
- Пояс алхимика → **мешочек** только для питьевых зелий; в маяк — только питьевые зелья; у маяка UI-квадрат для зелья (после Done применяется), пузырьки цвета зелья + таймер.
- Над 129 уровнем в Аду: **не убивать**, оставлять 1 HP + накладывать тошноту.
- `death_wear`: броня не ломается — остаётся минимум 1 прочность.
- Болезнь тотема: таймер показывается эффектом, иконка — тотем с красными глазами.
- Сборка: `./gradlew build --no-daemon`, `JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-25.0.3.9-hotspot'`.
- Тест-сервер: RCON `127.0.0.1:25575`, пароль `test123`, скрипт `C:/Users/alk/AppData/Local/hermes/cache/scratch/rcon.py` (жив; scratch чистится через 24 ч — если пропал, пересоздать).

## Файлы — НЕ закоммичено (последний коммит 48838da)
- Изменены: `MOD_DESCRIPTION_RU.txt`, `BalanceCommands.java`, `BalanceConfig.java`, `ServerBalance.java`, `mixin/RecipeMapMixin.java`, `banned_crafting_recipes.json`, `gen_saw_recipes.py`.
- Новые: `HallucinationEvents.java`, `HallucinationOverlay.java`, `LiminalDecorFeature.java`, `data/serverbalance/dimension/liminal.json`, `data/serverbalance/dimension_type/liminal.json`, stonecutting-рецепты дверей, `qplay.init.gradle` (проверить — возможно мусор).
- Собраны jar только до 1.0.2; работа лиминала ещё **не собрана в jar**.
- Шапка описания — 1.0.2, раздел liminal помечен 1.0.3 → решить, бампать ли версию.

## Следующий шаг
1. Собрать `./gradlew build`, прогнать на тест-сервере (лиминал + оверлей галлюцинаций — финальной приёмки пользователем ещё не было).
2. Закоммитить незакоммиченное отдельным коммитом (лиминал/галлюцинации/visuals), при желании бамп до 1.0.3.
3. Дальше — по запросу пользователя; явной очереди задач нет.
