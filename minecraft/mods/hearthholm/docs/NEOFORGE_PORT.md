# Промт для нового чата: перенос Hearthholm с Fabric на NeoForge

Скопируй всё ниже линии в новый чат.

---

Переносим мой мод **Hearthholm** с Fabric на **NeoForge**. Отвечай по-русски, кратко.

## Где что лежит
- Репозиторий `OpeRaGTX/AIGOOGLE` (публичный). Свежая работа на ветке **`claude/lucid-hypatia-ri79og`**, начинай от неё.
- Мод: `minecraft/mods/hearthholm/`. Сначала прочитай `CLAUDE.md` в корне и `minecraft/mods/hearthholm/HANDOFF.md`
  (там журнал всех волн и устройство систем). Волны описаны в `docs/waves/*.md`.
- Сейчас: Minecraft **26.3**, Fabric Loader 0.20.1, Loom 1.19, маппинги Mojang, **Java 25**.
  Около 620 java-файлов (main + client + gametest).
- JDK: `D:\local mode\.jdk\jdk-25.0.5+8`, `GRADLE_USER_HOME=D:\local mode\.gradle`. Вывод Gradle пиши в файл и показывай
  только ошибки.

## Цель
1. Тот же мод на NeoForge для MC 26.3: все возможности, тексты, арт и данные без изменений.
2. Старые сохранения должны открываться. Для этого не меняй modid `hearthholm`, id реестров (блоки, предметы, сущности,
   меню, частицы, звуки), формат сохранений (Codec'и SavedData и сущностей) и пути `data/` и `assets/`.
3. После полного паритета: умнее маршруты NPC и красивее визуал (план ниже).

## Шаг 0 — проверка, прежде чем что-то менять
- Найди актуальную версию NeoForge для MC 26.3 и плагин сборки (ModDevGradle). Если NeoForge для 26.3 ещё нет,
  остановись и спроси меня: подождать, или переносить на ближайшую версию MC, где он есть.
- Используй навыки `mc-project-detect`, `minecraft-modding`, `mc-source-lookup`. Для приёмов переноса бери
  `fabric-version-porting`, после каждого шага сборки — `mc-build-loop`. Настоящие сигнатуры NeoForge API ищи по
  исходникам, не по памяти.
- Задай мне ключевые вопросы одним списком (навык `plan-first`). Например: переносить на месте на новой ветке
  `neoforge-port` (рекомендую, Fabric-версия остаётся в истории) или отдельной папкой; как поступить с тестами (см. ниже).

## Что завязано на Fabric (составлено по импортам)
| Fabric | Что взять в NeoForge |
|---|---|
| `ModInitializer` / `ClientModInitializer`, `fabric.mod.json` | `@Mod` + конструктор с `IEventBus`, `neoforge.mods.toml`, клиентская часть через `Dist.CLIENT` |
| Регистрация через `Registry.register` | `DeferredRegister` (блоки, предметы, сущности, BE, меню, частицы, вкладка, звуки) |
| `FabricDefaultAttributeRegistry` | `EntityAttributeCreationEvent` |
| `FabricBlockEntityTypeBuilder`, `FabricParticleTypes`, `FabricCreativeModeTab` | ванильные конструкторы + `DeferredRegister` |
| `PayloadTypeRegistry`, `ServerPlayNetworking`, `ClientPlayNetworking` (~60 мест) | `RegisterPayloadHandlersEvent` + `PacketDistributor` / `context.reply`; сами `CustomPacketPayload` и `StreamCodec` остаются |
| `ExtendedMenuType` / `ExtendedMenuProvider` | `IMenuTypeExtension.create` + `openMenu(provider, buf -> …)` |
| `ServerTickEvents`, `ClientTickEvents`, `ServerChunkEvents`, `ServerEntityEvents` | `ServerTickEvent.Post`, `ClientTickEvent.Post`, `ChunkEvent.Load`, `EntityJoinLevelEvent` |
| `ServerLivingEntityEvents` (AFTER_DAMAGE, ALLOW_DEATH…) | `LivingDamageEvent.Post`, `LivingIncomingDamageEvent`, `LivingDeathEvent` |
| `UseBlockCallback`, `UseItemCallback`, `AttackBlockCallback`, `PlayerBlockBreakEvents` | `PlayerInteractEvent.*`, `BlockEvent.BreakEvent` |
| `CommandRegistrationCallback` | `RegisterCommandsEvent` |
| `FakePlayer` | `FakePlayerFactory` |
| `HudElementRegistry` / `VanillaHudElements` | `RegisterGuiLayersEvent` |
| `EntityRendererRegistry`, `ParticleProviderRegistry`, `LevelRenderContext`, `RenderStateDataKey` | `EntityRenderersEvent.RegisterRenderers`, `RegisterParticleProvidersEvent`, `RenderLevelStageEvent`, свои поля в render state |
| `FabricLoader` (проверки модов / среды) | `ModList`, `FMLEnvironment` |
| Миксины (18 шт.: `WalkNodeEvaluatorMixin`, `HostileTargetMixin`, `BreakDoorGoalMixin`, `MobSpawnMixin`, `CropGrowthMixin`, `FireBlockMixin`, `ServerExplosionMixin`, `DualWieldAttackMixin`, `Plane*Mixin`, аксессоры…) | NeoForge тоже поддерживает миксины. Где есть событие (рост культур, спавн, взрыв, цель моба), лучше заменить событием, остальные оставить; class tweaker → access transformer |
| Клиентские гейм-тесты Fabric (`FabricClientGameTest`, 88 классов, скриншоты) | Прямого аналога нет. Предложи план: логику переносим в NeoForge GameTest, скриншоты — отдельным клиентским прогоном. Спроси меня перед тем, как выбрасывать что-то из тестов |

## Порядок работы
1. Сборка: ModDevGradle, `neoforge.mods.toml`, конфиг миксинов, `runClient`. Добейся, чтобы пустой мод грузился.
2. Реестры → сеть → события → меню и экраны → рендер и HUD → миксины. Собирай после каждого блока.
3. Запусти клиент: мир с поселением, набег, лаборатория, лагерь самураев (`docs/waves/W9.md`).
   Сравни с Fabric-версией.
4. Тесты по договорённости из шага 0.
5. Упаковка для официального лаунчера: профиль NeoForge и jar в `.minecraft/mods`. Установщик NeoForge скачивать
   только с моего разрешения. Перед первым запуском со старым миром сделай резервную копию сохранения.
6. Обнови `HANDOFF.md`, `README.md`, `CLAUDE.md` (команды сборки, тестов и деплоя для NeoForge) и навык
   `minecraft-launcher-run`.

## После паритета (отдельными волнами)
- **Маршруты NPC.** Сам NeoForge их не улучшит: поиск пути (A*) там тот же ванильный. Улучшать будем своим кодом.
  Варианты: своя `PathNavigation` для поселенцев, сетка дорог/вейпоинтов поселения (A* по графу улиц + ванильный путь на
  последних метрах), кэш маршрутов дом↔работа, обход толпы, проход дверей и калиток палисада без застреваний.
  Правила из `CLAUDE.md` о путях (п. 4–5) остаются.
- **Визуал.** Модели сущностей и блоков, анимации, частицы, шейдерные эффекты через события рендера NeoForge.
  Арт по-прежнему рисует Claude (скрипты `tools/gen_*_tex.py`).

## Правила (обязательно)
- Никогда не делай `git push` без моей просьбы; коммить локально. Не добавляй и не коммить `GEMINI.md`
  (там токен; репозиторий публичный).
- Не запускай игру и тесты и не трогай `.minecraft/mods`, пока запущен мой Minecraft (проверяй `Get-Process javaw`).
- Не гоняй весь набор тестов сразу. Мою почту никуда не передавай.
- Тексты только через `tools/gen_lang.py` + `tools/wN_texts.py`. В русских строках без прошедшего времени с родом.
- Рецепты на тегах, после правки рецептов перегенерируй `recipe_book.json` (`tools/gen_recipe_book.py`).
