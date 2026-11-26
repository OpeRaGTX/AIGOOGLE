# Заказ Eryzen22 (FunPay #NA4LGE7C) — эдит Audi A5 Sportback «Ночной дождь»

Превью с водяным знаком — **сб 28.11**. Продажа машины, аудитория Молдова. Финал MP4 1080×1920, 14–15 с.
Референс @alxbtwfx (BMW E34, 420K просмотров, 67K лайков): горизонталь 2880×1080, 9 с, трек «MIRROR (Slowed)» —
ASTXR, !NFNX, MC ETERNA.

## Решения режиссёра
- **Формат: гибрид.** Хук (шоты 01–02) идёт с полосами 2.39:1, а на дропе (1,5 с) полосы разъезжаются и до конца кадр
  полноэкранный 9:16. Полосы на весь ролик съедают ~45 % экрана телефона и дают крошечную машину. Гибрид сохраняет
  кино-вход референса и даёт полный экран на продающих кадрах. Финальная плашка — снова в полосах (место под текст).
- **Машина стоит во всех кадрах.** Движение даёт камера, дождь, пар и отражения. Едущая машина в Veo почти всегда
  ломает диски и кольца, а покупатель увидит «другие» колёса.
- **Номер «MD TFF 574» оставляем.** Это реальное объявление, номер подтверждает «та самая машина». ИИ номер искажает, поэтому
  в монтаже поверх кадров 02, 05, 14 кладём настоящий номер, вырезанный из `ext_10`/`ext_07` (трекинг или статичная
  накладка + лёгкий блюр). Если заказчик захочет скрыть номер — заменить в промптах на «a plain blank plate».
- **Честность продажи:** в салоне не показываем крупно приборку с горящими контрольными лампами (на `int_03` горит
  красная) — шот 11 генерируем «no warning lights», и это только подсветка. Царапины на заднем бампере (`ext_08`) не
  подчёркиваем, но и не «лечим» (в макро 09 бампер вне кадра). Диски, цвет, салон — строго как на фото.
- **Второй вариант концепции (если заказчику нужен ещё ролик):** мокрый подземный паркинг с белыми LED-полосами
  на потолке, холодный бело-синий свет. Сильнее показывает графитовый цвет, современнее для молодёжи, но слабее как
  «кино». Основной — дождь в старом городе.

## Мастер-стиль (уже вставлен в каждый промпт ниже)
```
Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16.
```
## Consistency rules (машина)
```
Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather.
No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
Для салона — свой блок, тоже вставлен в промпты 10–13.

## v3 (26.11): генерация клипов от одного кадра — ОСНОВНОЙ способ
Тест «первый + последний кадр» (C01, `inbox/C01_try1_frames2video.mp4`) провалился: K01 и K02 слишком разные (другая
точка, другие фонари), модель прячет разрыв за стеной воды и в конце прыгает на последний кадр. Так делают и Veo, и Omni.
**Решение:** каждый ключевой кадр анимируем отдельно (только первый кадр), камера в клипе движется В СТОРОНУ следующего
кадра; склейки на долю + motion blur/смаз по направлению движения → глаз читает непрерывный облёт (у референса тоже 3
склейки). «Первый + последний кадр» пробуй только на близких парах: K02→K03, K06→K07, K08→K09 — если выйдет чисто, возьмём.
Из теста `C01_try1` можно взять 0,0–1,0 с (фары включаются) как запасной хук.

Модель: Veo 3.1 Quality (или та, что победила в тесте). 9:16. Звук не нужен. В бот: `V01…V11` по порядку.

| Клип | Из кадра | Генерировать | В ролике | Движение камеры |
|---|---|---|---|---|
| V01 | K01 | 6 с | 0,00–1,07 + продолжение до 1,60 | The camera glides slowly forward low over the wet cobblestones toward the car |
| V02 | K02 | 4 с | 1,60–2,72 | The camera slides slowly to the left across the front of the car, from the right headlight toward the grille, staying at bumper height |
| V03 | K03 | 4 с | 2,72–3,83 | Slow arc to the left around the nose of the car, the four rings pass through the frame; raindrops roll down the chrome |
| V04 | K04 | 4 с | 3,83–4,90 | The camera moves slowly backward along the left side of the car from the front left corner, low, reflections of lamps slide along the wet paint |
| V05 | K05 | 6 с | 4,90–6,57 | Slow tracking shot backward past the rear left wheel toward the rear corner of the car; the wheel does not rotate and keeps its exact spoke design |
| V06 | K06 | 4 с | 6,57–7,66 | Slow push-in toward the glowing left tail light; light steam drifts from the exhaust |
| V07 | K07 | 4 с | 7,66–9,43 | Very slow push-in on the tail light and the "A5" badge, then the camera starts to rise upward over the boot lid |
| V08 | K08 | 4 с | 9,43–10,54 | Inside the cabin: the camera glides slowly forward between the front headrests toward the steering wheel; raindrops run down the windshield, street lights blur outside |
| V09 | K09 | 4 с | 10,54–11,61 | Slow orbit around the gear selector from left to right, light glints move over the aluminium trim |
| V10 | K10 | 4 с | 11,61–12,17 | Slow lateral move to the right across the beige seats toward the rain-covered passenger window |
| V11 | K11 | 8 с | 12,17–16,00 | Slow pull-back and a gentle crane up, the car stays centred, leaves drift across the wet cobblestones |

### Промпты Veo v3 (прикладываешь только ключевой кадр)
**V01** · кадр `K01` · 6 с
```
Image-to-video, photoreal night car commercial. ONE smooth continuous camera move, constant exposure, no cuts, no scene change, no flashes. Light steady drizzle: thin rain streaks only, no splashes, no spray, no water sheets, nothing hits the lens. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked, its wheels do not turn. Same street and lamps, reflections ripple gently in the puddles. No new objects, no people, no text. Camera: The camera glides slowly forward low over the wet cobblestones toward the car. At 0.5 seconds the headlights and LED daytime-running lights switch on smoothly (a soft glow, not a blinding flash) and stay on. Keep moving forward slowly.
```
**V02** · кадр `K02` · 4 с
```
Image-to-video, photoreal night car commercial. ONE smooth continuous camera move, constant exposure, no cuts, no scene change, no flashes. Light steady drizzle: thin rain streaks only, no splashes, no spray, no water sheets, nothing hits the lens. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked, its wheels do not turn. Headlights and tail lights stay on at constant brightness. Same street and lamps, reflections ripple gently in the puddles. No new objects, no people, no text. Camera: The camera slides slowly to the left across the front of the car, from the right headlight toward the grille, staying at bumper height.
```
**V03** · кадр `K03` · 4 с
```
Image-to-video, photoreal night car commercial. ONE smooth continuous camera move, constant exposure, no cuts, no scene change, no flashes. Light steady drizzle: thin rain streaks only, no splashes, no spray, no water sheets, nothing hits the lens. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked, its wheels do not turn. Headlights and tail lights stay on at constant brightness. Same street and lamps, reflections ripple gently in the puddles. No new objects, no people, no text. Camera: Slow arc to the left around the nose of the car, the four rings pass through the frame; raindrops roll down the chrome.
```
**V04** · кадр `K04` · 4 с
```
Image-to-video, photoreal night car commercial. ONE smooth continuous camera move, constant exposure, no cuts, no scene change, no flashes. Light steady drizzle: thin rain streaks only, no splashes, no spray, no water sheets, nothing hits the lens. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked, its wheels do not turn. Headlights and tail lights stay on at constant brightness. Same street and lamps, reflections ripple gently in the puddles. No new objects, no people, no text. Camera: The camera moves slowly backward along the left side of the car from the front left corner, low, reflections of lamps slide along the wet paint.
```
**V05** · кадр `K05` · 6 с
```
Image-to-video, photoreal night car commercial. ONE smooth continuous camera move, constant exposure, no cuts, no scene change, no flashes. Light steady drizzle: thin rain streaks only, no splashes, no spray, no water sheets, nothing hits the lens. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked, its wheels do not turn. Headlights and tail lights stay on at constant brightness. Same street and lamps, reflections ripple gently in the puddles. No new objects, no people, no text. Camera: Slow tracking shot backward past the rear left wheel toward the rear corner of the car; the wheel does not rotate and keeps its exact spoke design.
```
**V06** · кадр `K06` · 4 с
```
Image-to-video, photoreal night car commercial. ONE smooth continuous camera move, constant exposure, no cuts, no scene change, no flashes. Light steady drizzle: thin rain streaks only, no splashes, no spray, no water sheets, nothing hits the lens. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked, its wheels do not turn. Headlights and tail lights stay on at constant brightness. Same street and lamps, reflections ripple gently in the puddles. No new objects, no people, no text. Camera: Slow push-in toward the glowing left tail light; light steam drifts from the exhaust.
```
**V07** · кадр `K07` · 4 с
```
Image-to-video, photoreal night car commercial. ONE smooth continuous camera move, constant exposure, no cuts, no scene change, no flashes. Light steady drizzle: thin rain streaks only, no splashes, no spray, no water sheets, nothing hits the lens. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked, its wheels do not turn. Headlights and tail lights stay on at constant brightness. Same street and lamps, reflections ripple gently in the puddles. No new objects, no people, no text. Camera: Very slow push-in on the tail light and the "A5" badge, then the camera starts to rise upward over the boot lid. The badge stays crisp and correctly spelled.
```
**V08** · кадр `K08` · 4 с
```
Image-to-video, photoreal night car commercial. ONE smooth continuous camera move, constant exposure, no cuts, no scene change, no flashes. Light steady drizzle: thin rain streaks only, no splashes, no spray, no water sheets, nothing hits the lens. Keep the car interior exactly as in the image: rigid body, no morphing, buttons, logos and materials stay sharp and stable. No new objects, no people, no text. Camera: Inside the cabin: the camera glides slowly forward between the front headrests toward the steering wheel; raindrops run down the windshield, street lights blur outside.
```
**V09** · кадр `K09` · 4 с
```
Image-to-video, photoreal night car commercial. ONE smooth continuous camera move, constant exposure, no cuts, no scene change, no flashes. Light steady drizzle: thin rain streaks only, no splashes, no spray, no water sheets, nothing hits the lens. Keep the car interior exactly as in the image: rigid body, no morphing, buttons, logos and materials stay sharp and stable. No new objects, no people, no text. Camera: Slow orbit around the gear selector from left to right, light glints move over the aluminium trim.
```
**V10** · кадр `K10` · 4 с
```
Image-to-video, photoreal night car commercial. ONE smooth continuous camera move, constant exposure, no cuts, no scene change, no flashes. Light steady drizzle: thin rain streaks only, no splashes, no spray, no water sheets, nothing hits the lens. Keep the car interior exactly as in the image: rigid body, no morphing, buttons, logos and materials stay sharp and stable. No new objects, no people, no text. Camera: Slow lateral move to the right across the beige seats toward the rain-covered passenger window.
```
**V11** · кадр `K11` · 8 с
```
Image-to-video, photoreal night car commercial. ONE smooth continuous camera move, constant exposure, no cuts, no scene change, no flashes. Light steady drizzle: thin rain streaks only, no splashes, no spray, no water sheets, nothing hits the lens. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked, its wheels do not turn. Headlights and tail lights stay on at constant brightness. Same street and lamps, reflections ripple gently in the puddles. No new objects, no people, no text. Camera: Slow pull-back and a gentle crane up, the car stays centred, leaves drift across the wet cobblestones.
```

**Если в клипе снова «стена воды»:** допиши в начало `No heavy rain, almost no rain in front of the camera.`
**Если машина плывёт к концу:** бери первые 2–3 с, монтажу этого хватает (в ролике клип идёт ~1 с).


## v2 (план и тайминг; переходы «первый+последний кадр» — только для близких пар)
Референс — по сути один пролёт камеры Blender вокруг машины, всего 3 склейки (1,8 / 3,5 / 7,9 с). Делаем так же:
**11 ключевых кадров K01–K11 по кругу машины → 10 переходов C01–C10, каждый начинается ровно с последнего кадра
предыдущего.** Склеек «в лоб» нет: стыки спрятаны в одинаковый кадр, монтажный чат делает speed ramp внутри каждого
перехода (медленно на ключевом кадре, быстро в середине — как в референсе).

Маршрут камеры: перед в темноте → фары вспыхивают → кольца → левый угол → колесо → вдоль борта → задняя 3/4 →
фонарь A5 → над багажником сквозь заднее стекло в салон → руль → селектор → сиденья → сквозь боковое стекло наружу → финал.

### Трек
**`inbox/track.m4a`** — готовый отрезок 16,0 с из полного «MIRROR (Slowed)» (`inbox/track_full.m4a`, 60 с), начало
**17,26 с полного трека** = ровно то место, что в референсе (совпадение 0,91). Темп **108 BPM**, доля 0,555 с.
Тайминги ниже — от начала `track.m4a`:
- доли 0,53 · 1,07 · 1,60 · 2,18 · 2,72 · 3,27 · 3,83 · 4,37 · 4,90 · 5,46 · 6,01 · 6,57 · 7,11 · 7,66 · 8,22 · 8,78 ·
  **9,43** · 9,98 · 10,52 · 11,08 · **11,61** · **12,17** · 12,72 · 13,27 · 13,82 · 14,37 · 14,91 · 15,46 · **16,00**;
- 0,0–0,5 вступление (тишина → фары на 0,53); 8,5–9,4 провал (затишье перед проходом в салон);
  **9,43** удар — камера сквозь заднее стекло; 9,4–11,6 ровный бит (салон); **11,61** сильный удар — выход наружу;
  **12,17** — появление плашки; 12,5–13,0 пик громкости; **16,00** финальный удар → жёсткий срез в чёрный (трек обрезан тут).
Хронометраж ролика — **16,0 с**.

### Как генерировать (порядок важен)
1. **Сначала локация L00** (без машины). Промпт:
```
Create a location plate for a car commercial, vertical 9:16, photoreal. An empty narrow historic street in an old Eastern European city at night in cold autumn rain (old Chișinău centre look): two- and three-storey 19th-century stone houses with ornate facades, wrought-iron balconies and a few warmly lit windows on both sides, dark wet cobblestones with deep mirror-like puddles, scattered yellow and orange fallen leaves stuck to the stones. In the centre of the street, 5 m from the camera, an EMPTY clear spot where a car will be placed later. Three vintage cast-iron street lamps with warm sodium light (~2000K): one behind the empty spot on the right, two further down the street, their light reflecting in long streaks in the puddles. Light haze and fog down the street, visible rain streaks backlit by the lamps, teal-blue shadows and deep rich blacks, warm orange highlights. Camera at knee height (50 cm), 24mm lens, looking straight down the street, slight perspective. Full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range. No cars, no people, no animals, no text, no signs, no shop names, no modern objects, no watermark.
```
   Сгенерируй 2–3 варианта, выбери один и прикладывай его ко всем внешним кадрам как «the location reference».

2. **Ключевые кадры K01–K11 по порядку в одном чате.** К каждому прикладываешь: исходное фото + `L00` + предыдущий K.
   Проверка каждого: кольца, LED-полоса фар, рисунок дисков, «A5», силуэт лифтбека, тот же свет и та же улица.
3. **Переходы в Veo — режим «первый и последний кадр».** Лучше всего в **Google Flow** (labs.google/flow, та же подписка
   Gemini): «Кадры в видео» / Frames to Video → первый кадр = K(n), последний = K(n+1), промпт перехода ниже. 8 с —
   нормально, монтаж ускорит. Если доступен только чат Gemini без последнего кадра — прикладывай K(n) и тот же промпт;
   стыки тогда спрячем вспышкой/блюром в бит, но цельность будет слабее.
4. **В бот:** картинки `K01…K11` (файлами, не сжатыми) и видео `C01…C10` строго по порядку. Если какой-то переход не
   вышел — пришли что есть, переход заменим ускоренным наездом.

### Тайминг (для монтажного чата)
| Переход | От → до | Тайминг | Длина | Что происходит / акцент |
|---|---|---|---|---|
| C01 | K01 → K02 | 0.00–1.60 | 3 доли | Хук. Фары вспыхивают ровно на 1-й доле (0,53 с) |
| C02 | K02 → K03 | 1.60–2.72 | 2 доли | склейки нет: наезд с фары на кольца |
| C03 | K03 → K04 | 2.72–3.83 | 2 доли | облёт носа |
| C04 | K04 → K05 | 3.83–4.90 | 2 доли | быстрый трекинг вдоль борта к заднему колесу (K05 = заднее левое) |
| C05 | K05 → K06 | 4.90–6.57 | 3 доли | отъезд от колеса и облёт заднего угла |
| C06 | K06 → K07 | 6.57–7.66 | 2 доли | наезд на фонарь + рык мотора |
| C07 | K07 → K08 | 7.66–9.43 | 3 доли | проход в салон: удар 9,43 = камера проходит сквозь заднее стекло |
| C08 | K08 → K09 | 9.43–10.54 | 2 доли | руль → селектор |
| C09 | K09 → K10 | 10.54–11.61 | 2 доли | селектор → сиденья |
| C10 | K10 → K11 | 11.61–16.00 | до конца | выход сквозь боковое стекло на ударе 11,61 → финал, плашка на 12,17, срез в чёрный на 16,00 |

### Промпты ChatGPT — ключевые кадры
Формула, которая сработала на K02: **первая строка — план и где стоит камера (сторона машины + метры)**, потом что в какой части кадра. «Правая/левая» — сторона самой машины. Если кадр вышел далеко — повтори с «even closer» и приложи исходник.
**K02 уже готов** (кадр, который ты прислал). Если перегенерировать — промпт ниже.

**K01** — приложи `ext_07_front_straight.jpg` + `L00`
```
WIDE SHOT, camera on the ground 4 m straight in front of the car. Attach: ext_07_front_straight.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Framing: The car is centred and fills the middle 60% of the frame width, the street with lamps behind it. Headlights and DRL are OFF: the car is a dark silhouette lit only by the street lamp behind it, puddle in the foreground. 24mm lens. Clean glossy paint covered with fine small raindrops, not dirty, no blotchy stains or water spots. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**K02** — приложи `ext_02_front34_right_low.jpg` + `L00` + предыдущий K
```
CLOSE-UP, camera at the FRONT RIGHT corner of the car, at bumper height, 1.2 m away. Attach: ext_02_front34_right_low.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Continue the previous keyframe (attached): the SAME street, houses, lamp positions, rain, puddles, leaves and colour grade; only the camera position changes. Framing: The car's RIGHT headlight is in the centre-left of the frame with its LED DRL strip ON and glowing, the right flank and mirror run to the left edge, the grille with the four rings and the plate are cut by the right edge. Warm reflections in the puddle below. 35mm lens, shallow depth of field. Clean glossy paint covered with fine small raindrops, not dirty, no blotchy stains or water spots. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**K03** — приложи `ext_10_front_wide.jpg` + `L00` + предыдущий K
```
EXTREME CLOSE-UP MACRO, camera 30 cm from the grille, slightly from the right. Attach: ext_10_front_wide.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Continue the previous keyframe (attached): the SAME street, houses, lamp positions, rain, puddles, leaves and colour grade; only the camera position changes. Framing: The chrome four rings fill the centre third of the frame, raindrops beading on the chrome and the grille, the glow of the right headlight as soft bokeh at the left edge. 100mm macro, very shallow depth of field. Clean glossy paint covered with fine small raindrops, not dirty, no blotchy stains or water spots. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**K04** — приложи `ext_06_front34_left_low.jpg` + `L00` + предыдущий K
```
CLOSE-UP, camera at the FRONT LEFT corner of the car, low at bumper height, 1.2 m away. Attach: ext_06_front34_left_low.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Continue the previous keyframe (attached): the SAME street, houses, lamp positions, rain, puddles, leaves and colour grade; only the camera position changes. Framing: The car's LEFT headlight with its LED DRL strip ON is in the centre-right of the frame, the left flank and the front left wheel run to the right edge, the grille with the rings is cut by the left edge. 28mm lens. Clean glossy paint covered with fine small raindrops, not dirty, no blotchy stains or water spots. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**K05 — готов: вышло ЗАДНЕЕ левое колесо, это принято (переходы C04/C05 переписаны под него).** Промпт для перегенерации —
приложи `ext_05_side_left_doors.jpg` + `L00` + предыдущий K
```
EXTREME CLOSE-UP, camera 50 cm from the front left wheel at hub height, from the side. Attach: ext_05_side_left_doors.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Continue the previous keyframe (attached): the SAME street, houses, lamp positions, rain, puddles, leaves and colour grade; only the camera position changes. Framing: The exact silver multi-spoke alloy wheel from the photo fills 70% of the frame, raindrops on the tyre and rim, the wet wheel arch above, puddle reflection below. 50mm lens. Clean glossy paint covered with fine small raindrops, not dirty, no blotchy stains or water spots. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**K06** — приложи `ext_01_rear34_left.jpg` + `L00` + предыдущий K
```
MEDIUM SHOT, camera low behind the REAR LEFT corner of the car, 2 m away. Attach: ext_01_rear34_left.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Continue the previous keyframe (attached): the SAME street, houses, lamp positions, rain, puddles, leaves and colour grade; only the camera position changes. Framing: The car's left tail light glowing red is in the centre of the frame, the left flank recedes to the left edge, the rear with the plate and the "A5" badge goes to the right; light steam from the exhaust, red reflections in the puddle. 28mm lens. Clean glossy paint covered with fine small raindrops, not dirty, no blotchy stains or water spots. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**K07** — приложи `ext_08_taillight_detail.jpg` + `L00` + предыдущий K
```
EXTREME CLOSE-UP MACRO, camera 40 cm from the boot lid. Attach: ext_08_taillight_detail.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Continue the previous keyframe (attached): the SAME street, houses, lamp positions, rain, puddles, leaves and colour grade; only the camera position changes. Framing: The glowing left tail light fills the left half of the frame, the chrome "A5" badge is in the right half, sharp and correctly spelled, raindrops on the paint, red glow on wet metal. 100mm macro, very shallow depth of field. Clean glossy paint covered with fine small raindrops, not dirty, no blotchy stains or water spots. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**K08** — приложи `int_01_steering_wheel.jpg` + предыдущий K
```
MEDIUM CLOSE-UP from over the driver's shoulder (camera between the front headrests). Attach: int_01_steering_wheel.jpg. Use the attached photo as the exact reference for this interior and keep it the SAME: Audi A5 8T interior, light beige leather, black dashboard, aluminium trim, the same steering wheel, gear selector, MMI controls and buttons in the same places. Change ONLY the light and the view outside the windows. Continue the previous keyframe (attached): the SAME street, houses, lamp positions, rain, puddles, leaves and colour grade; only the camera position changes. Framing: The steering wheel with the four-rings logo in the lower centre, the glowing instrument cluster behind it, rain on the windshield above with warm street lights blurred outside. 24mm lens. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No people, no text on screens beyond what is in the photo, no warning lights, no added features, no changed materials or colours.
```
**K09** — приложи `int_04_gear_shifter_mmi.jpg` + предыдущий K
```
CLOSE-UP from above and behind, camera 40 cm from the gear selector. Attach: int_04_gear_shifter_mmi.jpg. Use the attached photo as the exact reference for this interior and keep it the SAME: Audi A5 8T interior, light beige leather, black dashboard, aluminium trim, the same steering wheel, gear selector, MMI controls and buttons in the same places. Change ONLY the light and the view outside the windows. Continue the previous keyframe (attached): the SAME street, houses, lamp positions, rain, puddles, leaves and colour grade; only the camera position changes. Framing: The automatic gear selector and the MMI knob with aluminium trim fill the centre of the frame, beige leather seats at the left and right edges, no cables. 50mm lens, shallow depth of field. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No people, no text on screens beyond what is in the photo, no warning lights, no added features, no changed materials or colours.
```
**K10** — приложи `int_02_front_seats.jpg` + предыдущий K
```
MEDIUM SHOT from the open driver's door side, camera at seat height. Attach: int_02_front_seats.jpg. Use the attached photo as the exact reference for this interior and keep it the SAME: Audi A5 8T interior, light beige leather, black dashboard, aluminium trim, the same steering wheel, gear selector, MMI controls and buttons in the same places. Change ONLY the light and the view outside the windows. Continue the previous keyframe (attached): the SAME street, houses, lamp positions, rain, puddles, leaves and colour grade; only the camera position changes. Framing: Both front seats in light beige leather fill the frame, clean and well kept, the passenger side window on the right with rain on the glass, warm street light casting soft rain shadows on the leather. 35mm lens. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No people, no text on screens beyond what is in the photo, no warning lights, no added features, no changed materials or colours.
```
**K11** — приложи `ext_04_front34_right.jpg` + `L00` + предыдущий K
```
WIDE SHOT, camera 7 m from the FRONT RIGHT corner of the car, at knee height. Attach: ext_04_front34_right.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Continue the previous keyframe (attached): the SAME street, houses, lamp positions, rain, puddles, leaves and colour grade; only the camera position changes. Framing: The whole car stands in the lower-middle part of the frame under a warm street lamp, headlights ON, long reflections in the puddles, historic facades; the top third of the frame is empty dark space for a title. 24mm lens. Clean glossy paint covered with fine small raindrops, not dirty, no blotchy stains or water spots. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```

### Промпты Veo — переходы (первый + последний кадр)
**C01** · первый `K01`, последний `K02`
```
Frames to video: the first image is the start frame and the second image is the end frame. One continuous, smooth, cinematic camera move with no cuts, the camera flies like a drone/gimbal, photoreal night rain. Keep the car exactly as in the images: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move, its wheels do not turn. Same street, same lights, rain keeps falling, reflections ripple in puddles. No new objects, no people, no text. Motion: The camera glides forward low over the wet cobblestones toward the front right corner of the car; at the start the headlights switch on with a bright bloom, then the camera keeps moving in toward the right headlight. Rain falls through the beams.
```
**C02** · первый `K02`, последний `K03`
```
Frames to video: the first image is the start frame and the second image is the end frame. One continuous, smooth, cinematic camera move with no cuts, the camera flies like a drone/gimbal, photoreal night rain. Keep the car exactly as in the images: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move, its wheels do not turn. Same street, same lights, rain keeps falling, reflections ripple in puddles. No new objects, no people, no text. Motion: The camera drifts left and slightly up from the right headlight to the grille and pushes in to a macro of the four rings; raindrops roll down the chrome.
```
**C03** · первый `K03`, последний `K04`
```
Frames to video: the first image is the start frame and the second image is the end frame. One continuous, smooth, cinematic camera move with no cuts, the camera flies like a drone/gimbal, photoreal night rain. Keep the car exactly as in the images: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move, its wheels do not turn. Same street, same lights, rain keeps falling, reflections ripple in puddles. No new objects, no people, no text. Motion: The camera arcs left around the nose of the car from the rings to the front LEFT corner, staying low; the left headlight glow comes into view.
```
**C04** · первый `K04`, последний `K05`
```
Frames to video: the first image is the start frame and the second image is the end frame. One continuous, smooth, cinematic camera move with no cuts, the camera flies like a drone/gimbal, photoreal night rain. Keep the car exactly as in the images: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move, its wheels do not turn. Same street, same lights, rain keeps falling, reflections ripple in puddles. No new objects, no people, no text. Motion: The camera descends and glides fast backward along the whole left side of the car, past the front wheel and both doors, to a close-up of the REAR left wheel; the wheels do NOT rotate and keep the exact spoke design, lamp reflections slide along the wet doors.
```
**C05** · первый `K05`, последний `K06`
```
Frames to video: the first image is the start frame and the second image is the end frame. One continuous, smooth, cinematic camera move with no cuts, the camera flies like a drone/gimbal, photoreal night rain. Keep the car exactly as in the images: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move, its wheels do not turn. Same street, same lights, rain keeps falling, reflections ripple in puddles. No new objects, no people, no text. Motion: The camera pulls back from the rear left wheel and swings out around the rear left corner into a rear three-quarter view with the glowing tail lights; light steam drifts from the exhaust.
```
**C06** · первый `K06`, последний `K07`
```
Frames to video: the first image is the start frame and the second image is the end frame. One continuous, smooth, cinematic camera move with no cuts, the camera flies like a drone/gimbal, photoreal night rain. Keep the car exactly as in the images: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move, its wheels do not turn. Same street, same lights, rain keeps falling, reflections ripple in puddles. No new objects, no people, no text. Motion: The camera pushes in from the rear three-quarter view to a macro of the glowing left tail light and the "A5" badge; the badge stays crisp and correctly spelled.
```
**C07** · первый `K07`, последний `K08`
```
Frames to video: the first image is the start frame and the second image is the end frame. One continuous, smooth, cinematic camera move with no cuts, the camera flies like a drone/gimbal, photoreal night rain. Keep the car exactly as in the images: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move, its wheels do not turn. Same street, same lights, rain keeps falling, reflections ripple in puddles. No new objects, no people, no text. Motion: The camera rises from the tail light over the boot lid and passes forward through the rear window into the cabin, then glides forward between the rear headrests and ends over the driver's shoulder on the steering wheel and the glowing cluster. Raindrops on the glass.
```
**C08** · первый `K08`, последний `K09`
```
Frames to video: the first image is the start frame and the second image is the end frame. One continuous, smooth, cinematic camera move with no cuts, the camera flies like a drone/gimbal, photoreal night rain. Keep the car exactly as in the images: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move, its wheels do not turn. Same street, same lights, rain keeps falling, reflections ripple in puddles. No new objects, no people, no text. Motion: Inside the cabin the camera moves down and right from the steering wheel to the gear selector and MMI knob; light glints over the aluminium trim.
```
**C09** · первый `K09`, последний `K10`
```
Frames to video: the first image is the start frame and the second image is the end frame. One continuous, smooth, cinematic camera move with no cuts, the camera flies like a drone/gimbal, photoreal night rain. Keep the car exactly as in the images: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move, its wheels do not turn. Same street, same lights, rain keeps falling, reflections ripple in puddles. No new objects, no people, no text. Motion: The camera rises and pulls back from the gear selector to reveal the beige leather front seats; rain shadows slide over the leather.
```
**C10** · первый `K10`, последний `K11`
```
Frames to video: the first image is the start frame and the second image is the end frame. One continuous, smooth, cinematic camera move with no cuts, the camera flies like a drone/gimbal, photoreal night rain. Keep the car exactly as in the images: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move, its wheels do not turn. Same street, same lights, rain keeps falling, reflections ripple in puddles. No new objects, no people, no text. Motion: The camera moves through the passenger side window out of the car into the rain and pulls back far to a wide front three-quarter view of the whole car standing under the street lamp; then a slow crane up.
```

### Монтаж v2 (поверх раздела «Монтаж» ниже)
- Каждый переход C(n): time-remap «ease in-out» — первые ~0,15 с и последние ~0,2 с близко к 1×, середина 3–6× с motion
  blur. Стык C(n)→C(n+1) приходится на один и тот же кадр K → зритель видит один пролёт.
- Стык приходится на долю из таблицы. Фары вспыхивают на 0,53. На 9,43 белая вспышка 2 кадра там, где камера проходит
  сквозь заднее стекло. На 8,22 рык мотора.
- Полосы 2.39:1 только на C01 до 1,07 с, потом раскрываются. На C10 после 12,2 с снова сходятся, в полосах плашка.
- Старые шоты 01–14 из раздела ниже — запасной вариант, если переходы во Flow не получатся.

## (Запасной вариант v1) Как генерировать (важно для качества)
1. **ChatGPT: один чат на всю машину.** Первым сообщением приложи `ext_10`, `ext_04`, `ext_05` и напиши: «This is the car for a
   whole series of images. Remember it exactly.» Дальше каждый шот — новое сообщение с приложенным исходником шота и промптом.
2. Генерируй **2–3 варианта на шот**, выбирай по чек-листу: кольца круглые и одинаковые · фары с той же LED-полосой ·
   диски того же рисунка · шильдик «A5» читается · кузов лифтбек (5 дверей, покатая крыша), не седан и не купе.
3. **Veo (Gemini): 4/6/8 с** — как в таблице. В монтаже из каждого клипа берёшь лучшие 0,6–1,2 с (часто середину).
   Генерируй по 2 версии кадров 01, 04, 14 — это хук, фирменный кадр и финал.

## Шот-лист v1 (запасной; тайминги пересчитать под 108 BPM)
| № | Тайминг | Тип кадра | Камера | Исходник | Переход | Акцент в бит |
|---|---|---|---|---|---|---|
| 01 | 0.0–1.5 | Хук: фара в темноте, макро | статика → микро-наезд | `ext_02_front34_right_low` | из чёрного; на 1,5 с вспышка | дроп: фары вспыхивают |
| 02 | 1.5–2.6 | Общий перед 3/4, низко | медленный наезд | `ext_06_front34_left_low` | склейка в бит | бочка |
| 03 | 2.6–3.4 | Фара, блум линзы | резкий zoom-in | `ext_02_front34_right_low` | zoom-in переход | бочка+снейр |
| 04 | 3.4–4.6 | Макро колец на решётке | медленный облёт | `ext_10_front_wide` | склейка | 2 доли |
| 05 | 4.6–5.3 | Анфас, сверхнизко, слепящие фары | статика + speed ramp | `ext_07_front_straight` | whip pan вправо | акцент |
| 06 | 5.3–6.2 | Макро колеса | медленный трекинг вдоль | `ext_05_side_left_doors` | склейка | бочка |
| 07 | 6.2–7.2 | Профиль, трекинг вдоль машины | боковой трекинг | `ext_03_side_front_left_vertical` | склейка | 2 доли |
| 08 | 7.2–8.0 | Задняя 3/4, фонари горят | медленный наезд | `ext_01_rear34_left` | склейка | бочка |
| 09 | 8.0–8.8 | Макро фонаря и шильдика A5 | облёт | `ext_08_taillight_detail` | whip pan в салон | снейр + рык мотора |
| 10 | 8.8–9.6 | Салон: руль | медленный наезд | `int_01_steering_wheel` | склейка | бочка |
| 11 | 9.6–10.3 | Приборка подсвечена | статика | `int_03_dashboard_cluster` | склейка | 2 доли |
| 12 | 10.3–11.0 | Селектор и MMI | медленный облёт | `int_04_gear_shifter_mmi` | склейка | бочка |
| 13 | 11.0–11.6 | Бежевая кожа сидений | трекинг | `int_02_front_seats` | whip pan наружу | снейр |
| 14 | 11.6–15.0 | Финал: общий план в дожде + плашка | медленный отъезд | `ext_04_front34_right` | вспышка → плашка | последний удар, затем дождь |

## Промпты ChatGPT (ключевые кадры, 9:16)
**01 · Хук: фара в темноте, макро** — приложи `ext_02_front34_right_low.jpg`
```
Attach: ext_02_front34_right_low.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Scene: Extreme close-up of the right headlight from a very low angle, total darkness around, only raindrops on the headlight glass catch faint lamp light, the lights are OFF at this moment, 85mm macro lens, very shallow depth of field. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**02 · Общий перед 3/4, низко** — приложи `ext_06_front34_left_low.jpg`
```
Attach: ext_06_front34_left_low.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Scene: Front three-quarter view from the left at bumper height, the car parked on the wet cobblestone street, headlights ON with warm reflections stretching in the puddle in front, historic houses with lit windows behind, 24mm lens, deep focus on the car. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**03 · Фара, блум линзы** — приложи `ext_02_front34_right_low.jpg`
```
Attach: ext_02_front34_right_low.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Scene: Close-up of the right headlight with the LED strip glowing, strong lens bloom and glow, raindrops on the lens of the camera, 50mm lens, background in soft bokeh of street lamps. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**04 · Макро колец на решётке** — приложи `ext_10_front_wide.jpg`
```
Attach: ext_10_front_wide.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Scene: Macro of the chrome four rings on the grille, rain droplets beading on the chrome and the grey paint of the bumper, warm lamp highlight sliding across the rings, 100mm macro, very shallow depth of field. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**05 · Анфас, сверхнизко, слепящие фары** — приложи `ext_07_front_straight.jpg`
```
Attach: ext_07_front_straight.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Scene: Straight-on front view from ground level, the camera almost touching the wet cobblestones, both headlights ON and glaring toward the lens, the number plate readable, rain sheets in the light, leaves on the ground in the foreground, 35mm lens. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**06 · Макро колеса** — приложи `ext_05_side_left_doors.jpg`
```
Attach: ext_05_side_left_doors.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Scene: Close-up of the front left wheel from low height, the exact silver multi-spoke alloy wheel from the photo, raindrops on the tyre and rim, puddle reflection under it, a warm lamp reflection on the door, 50mm lens. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**07 · Профиль, трекинг вдоль машины** — приложи `ext_03_side_front_left_vertical.jpg`
```
Attach: ext_03_side_front_left_vertical.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Scene: Side profile of the car from the left at door-handle height, the whole car in frame, lit windows of old houses and street lamps reflected along the wet doors, rain streaks, 35mm lens. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**08 · Задняя 3/4, фонари горят** — приложи `ext_01_rear34_left.jpg`
```
Attach: ext_01_rear34_left.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Scene: Rear three-quarter view from the left, low angle, red tail lights glowing and reflecting in the puddle, light steam drifting from the exhaust, wet cobblestone street behind with lamps, 28mm lens. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**09 · Макро фонаря и шильдика A5** — приложи `ext_08_taillight_detail.jpg`
```
Attach: ext_08_taillight_detail.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Scene: Macro of the glowing left tail light and the chrome "A5" badge on the boot lid, rain droplets on the paint and lens, red glow on wet metal, 100mm macro, very shallow depth of field. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```
**10 · Салон: руль** — приложи `int_01_steering_wheel.jpg`
```
Attach: int_01_steering_wheel.jpg. Use the attached photo as the exact reference for this interior and keep it the SAME: Audi A5 8T interior, light beige leather, black dashboard, aluminium trim, the same steering wheel, gear selector, MMI controls and buttons in the same places. Change ONLY the light and the view outside the windows. Scene: Driver's view of the steering wheel with the four-rings logo, dashboard backlight glowing, rain streaks on the windshield with blurred warm street lamps outside at night, soft ambient light on the beige leather, 35mm lens. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No people, no text on screens beyond what is in the photo, no warning lights, no added features, no changed materials or colours.
```
**11 · Приборка подсвечена** — приложи `int_03_dashboard_cluster.jpg`
```
Attach: int_03_dashboard_cluster.jpg. Use the attached photo as the exact reference for this interior and keep it the SAME: Audi A5 8T interior, light beige leather, black dashboard, aluminium trim, the same steering wheel, gear selector, MMI controls and buttons in the same places. Change ONLY the light and the view outside the windows. Scene: Close-up of the instrument cluster at night, the gauges glowing white and red, the centre screen lit, no warning lights, reflection of rain on the glass, 50mm lens, shallow depth of field. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No people, no text on screens beyond what is in the photo, no warning lights, no added features, no changed materials or colours.
```
**12 · Селектор и MMI** — приложи `int_04_gear_shifter_mmi.jpg`
```
Attach: int_04_gear_shifter_mmi.jpg. Use the attached photo as the exact reference for this interior and keep it the SAME: Audi A5 8T interior, light beige leather, black dashboard, aluminium trim, the same steering wheel, gear selector, MMI controls and buttons in the same places. Change ONLY the light and the view outside the windows. Scene: Close-up of the automatic gear selector and the MMI control knob with aluminium trim, soft warm light, beige leather seats at the edges of the frame, no cables, 50mm lens, shallow depth of field. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No people, no text on screens beyond what is in the photo, no warning lights, no added features, no changed materials or colours.
```
**13 · Бежевая кожа сидений** — приложи `int_02_front_seats.jpg`
```
Attach: int_02_front_seats.jpg. Use the attached photo as the exact reference for this interior and keep it the SAME: Audi A5 8T interior, light beige leather, black dashboard, aluminium trim, the same steering wheel, gear selector, MMI controls and buttons in the same places. Change ONLY the light and the view outside the windows. Scene: Front seats in light beige leather, clean and well kept, warm street light through the rain-covered side window casting soft moving rain shadows on the leather, 35mm lens. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No people, no text on screens beyond what is in the photo, no warning lights, no added features, no changed materials or colours.
```
**14 · Финал: общий план в дожде + плашка** — приложи `ext_04_front34_right.jpg`
```
Attach: ext_04_front34_right.jpg. Use the attached photo as the exact reference for the car and keep it the SAME car: grey metallic Audi A5 Sportback (8T facelift), 5-door liftback, identical body shape and proportions, the same paint colour, headlight shape with the LED daytime-running-light strip, single-frame grille with the four rings, bumpers and fog lights, the same silver multi-spoke alloy wheels, chrome window trim, badges and the Moldovan number plate "MD TFF 574". Change ONLY the environment, light and weather. Scene: Wide front three-quarter view from the right, the car parked in the middle of the empty rainy cobblestone street under a single warm street lamp, headlights ON, long reflections in the puddles, historic facades, empty dark space in the top third of the frame for a title, 24mm lens. Cinematic night car-commercial still. Cold autumn rain in an old European city street at night (historic Chișinău look), wet dark cobblestones with deep mirror puddles, scattered yellow autumn leaves, warm sodium street lamps (~2000K) against teal-blue shadows, deep rich blacks, light haze, rain streaks backlit by the lamps, raindrops beading on paint and glass. Photoreal, full-frame cinema camera look, subtle anamorphic flare, fine film grain, high dynamic range, vertical 9:16. No extra cars, no people, no text, no watermark, no distorted or extra logos, no changed wheels, no body kit, no lowering or widening, no added or removed damage, no CGI or cartoon look.
```

## Промпты Veo (image-to-video из ключевого кадра)
**01 · 4 с**
```
Image-to-video, photoreal night rain, cinematic. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move. No new objects, no people, no text. Camera and motion: The headlight and its LED daytime-running strip switch on at the 1.5-second mark with a bright bloom, lens glare spreads across the frame, rain falls through the light beam, very slow push-in. Duration 4 s.
```
**02 · 6 с**
```
Image-to-video, photoreal night rain, cinematic. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move. No new objects, no people, no text. Camera and motion: Slow dolly-in toward the front of the car, rain falls steadily, ripples move across the puddle, the reflections of the headlights tremble, mist drifts behind. Duration 6 s.
```
**03 · 4 с**
```
Image-to-video, photoreal night rain, cinematic. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move. No new objects, no people, no text. Camera and motion: Fast push-in toward the headlight with slight motion blur, the bloom pulses, raindrops slide down the headlight glass. Duration 4 s.
```
**04 · 6 с**
```
Image-to-video, photoreal night rain, cinematic. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move. No new objects, no people, no text. Camera and motion: Very slow orbit from left to right around the rings, droplets roll down the chrome, a warm highlight glides across the rings. The rings stay perfectly round and identical. Duration 6 s.
```
**05 · 4 с**
```
Image-to-video, photoreal night rain, cinematic. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move. No new objects, no people, no text. Camera and motion: Static camera, rain falls hard through the headlight beams, a puddle in the foreground ripples, light flares pulse slightly. Duration 4 s.
```
**06 · 6 с**
```
Image-to-video, photoreal night rain, cinematic. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move. No new objects, no people, no text. Camera and motion: Slow tracking move along the wheel from front to back, the wheel does NOT rotate and keeps the exact spoke design, rain splashes in the puddle. Duration 6 s.
```
**07 · 6 с**
```
Image-to-video, photoreal night rain, cinematic. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move. No new objects, no people, no text. Camera and motion: Smooth lateral tracking shot from front to rear along the parked car, reflections slide along the doors, rain falls. Duration 6 s.
```
**08 · 6 с**
```
Image-to-video, photoreal night rain, cinematic. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move. No new objects, no people, no text. Camera and motion: Slow push-in, light steam drifts from the exhaust pipes, the red reflections ripple in the puddle, rain falls. Duration 6 s.
```
**09 · 4 с**
```
Image-to-video, photoreal night rain, cinematic. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move. No new objects, no people, no text. Camera and motion: Very slow orbit to the right, the tail light glows, droplets roll down, the "A5" badge stays crisp and correctly spelled. Duration 4 s.
```
**10 · 4 с**
```
Image-to-video, photoreal, cinematic night. Keep the interior exactly as in the image: no morphing, buttons, logos and materials stay stable. No people, no text. Camera and motion: Slow push-in toward the steering wheel, raindrops run down the windshield, street lights outside blur and flicker. Duration 4 s.
```
**11 · 4 с**
```
Image-to-video, photoreal, cinematic night. Keep the interior exactly as in the image: no morphing, buttons, logos and materials stay stable. No people, no text. Camera and motion: Static, the gauge needles smoothly sweep up and return (start-up animation), backlight brightens. Duration 4 s.
```
**12 · 4 с**
```
Image-to-video, photoreal, cinematic night. Keep the interior exactly as in the image: no morphing, buttons, logos and materials stay stable. No people, no text. Camera and motion: Slow orbit around the gear selector, light glints move over the aluminium trim. Duration 4 s.
```
**13 · 4 с**
```
Image-to-video, photoreal, cinematic night. Keep the interior exactly as in the image: no morphing, buttons, logos and materials stay stable. No people, no text. Camera and motion: Slow lateral tracking across the seats, rain shadows slide over the leather. Duration 4 s.
```
**14 · 8 с**
```
Image-to-video, photoreal night rain, cinematic. Keep the car exactly as in the image: rigid body, no morphing, the four rings, badges, wheels and plate stay sharp and stable, the car is parked and does not move. No new objects, no people, no text. Camera and motion: Slow pull-back and slight crane up, rain falls, leaves drift across the wet cobblestones, the headlights glow. Duration 8 s.
```

## Монтаж (CapCut / AE)
- **0–1,5 с:** чёрный + шум дождя и далёкий гром → щелчок включения фар (SFX) ровно на дроп → белая вспышка 2 кадра,
  полосы 2.39:1 разъезжаются за 6 кадров.
- **Speed ramp:** 05 (1,0 → 0,3 → 1,0 на акценте), 09 (замедление на шильдике A5 перед whip pan), 14 (замедление 0,5 на
  последнем ударе).
- **Whip pan:** 05→06 вправо, 09→10 (снаружи в салон), 13→14 (из салона наружу). **Zoom-in переход:** 02→03.
- **SFX:** ровный дождь фоном весь ролик (−20 дБ), капли по стеклу в салоне, гром на 0,3 с, щелчок фар на 1,5 с,
  рык мотора/прогазовка на 8,0 с (09), низкий удар (sub-boom) на финальном ударе, в конце только дождь 1 с.
- **Цветокор:** тени в бирюзу, света в тёплый натрий, чёрный придавить (lift −), насыщенность красных фонарей +,
  кожа салона — тёплая и светлая (не уводить в жёлтый: цвет салона продаёт). Halation/bloom на фарах и фонарях.
- **Зерно:** 35 мм film grain 8–12 %, лёгкая виньетка. **Капли на линзу:** оверлей «rain on lens» (screen/add) на шотах
  01, 03, 05, 14; в салоне — оверлей капель на стекле.
- **Номер:** накладка настоящего номера на 02, 05, 14 (см. решения).
- **Плашка (14):** появление на последнем ударе, держится до конца, внизу ниже UI TikTok не опускать (безопасная зона:
  не ниже 1500 px по Y, не правее 900 px).

## Музыка (3 варианта)
| # | Вариант | Темп | Дроп |
|---|---|---|---|
| A | **Тот же трек, что у референса: «MIRROR (Slowed)»** (ASTXR, !NFNX, MC ETERNA) — уже доказал 420K на таком же формате | **108 BPM** (замерено) | фары на 0,53, главный удар 9,43 — **выбран, трек в `inbox/ref_track.m4a`** |
| B | Тёмный phonk (cowbell, дисторшн-808) | 130–145 BPM | на 1,5 с, второй удар на 8,0 с (вход в салон) |
| C | Slowed + reverb cinematic / drift-trap | 70–80 (slowed) или 140–150 (trap) | slowed: один большой дроп на 1,5 с и тихий салон; trap: дроп 1,5 с + ролл хэтов на 11–11,6 с перед финалом |
Рекомендация — **A** (узнаваемость тренда) или поиск в TikTok «car edit phonk slowed» с сортировкой по свежести.
Звук выбираем внутри TikTok при публикации, если трек есть в библиотеке — так ролик попадает в ленту звука.

## Текст на экране
Финальная плашка (на выбор):
1. **AUDI A5 SPORTBACK** · De vânzare · Chișinău  /  Продаётся · Кишинёв · [цена €] · [телефон]
2. **A5 SPORTBACK 2.0 TDI quattro** *(уточнить мотор и привод у заказчика)* · Stare excelentă · Detalii în DM  /  Отличное состояние · Пишите в директ
3. **Rain doesn't stop her.** · De vânzare · [preț] € · 999.md  /  Продаётся
Стиль: тонкий белый шрифт с широким трекингом (Montserrat/Helvetica Neue), модель — крупно жирным, серая линия-разделитель.

Подпись к посту (ро + ру):
«Audi A5 Sportback 🌧️ De vânzare în Chișinău — scrie-mi în DM / Продаётся, пишите в директ
#audi #audia5 #sportback #moldova #chisinau #caredit #rainedit #masinidevanzare #md»

## Риски генерации и что делать
| Что портится | Признак | Как спасать |
|---|---|---|
| Кольца Audi | овалы, 3 или 5 колец, слиплись | перегенерация; inpaint только зоны решётки; в крайнем случае накладка колец из `ext_10` |
| Диски | другой рисунок спиц, «вращаются» в Veo | в промпте «does NOT rotate»; если сломались — взять 2.5D-параллакс из `ext_05` (кадр 06) |
| Номер | каракули вместо TFF 574 | накладка настоящего номера в монтаже |
| Кузов | становится седаном/купе, меняется линия крыши | приложить ещё `ext_01` как референс силуэта; перегенерировать |
| Отражения | машина отражается «другой» или отражений нет | промпт «matching reflection of the same car»; в монтаже — зеркальная копия с блюром и волной |
| Салон | новые кнопки, другой руль, экраны с текстом | inpaint; или 2.5D-параллакс из исходника + свой цветокор и оверлей капель |
| Veo морфит в конце клипа | последние 1–2 с плывут | брать первые/средние 1–1,2 с, конец отрезать |
**2.5D-параллакс (запасной путь для любого шота):** исходное фото → отделить машину (CapCut «удалить фон» / Photoshop) →
фон — сгенерированная пустая улица в дожде → машина и фон двигаются с разной скоростью + оверлей дождя и бликов.
Машина при этом гарантированно 100 % настоящая.
