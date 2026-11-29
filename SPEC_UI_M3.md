# PixelVPN — Спецификация интерфейса Material Design 3 (`SPEC_UI_M3.md`)

Данный документ определяет жёсткие правила визуального дизайна, цветовой системы, компонентов и анимаций интерфейса **PixelVPN** в соответствии со стандартом **Google Material Design 3 (Material You)**.

---

## 1. Жёсткие правила вёрстки (Design Guardrails)

1. **Запрет на нативные виджеты Windows**: не используются стандартные рамки окна (`decorations: false` в `tauri.conf.json`), системные скроллбары, нативные `<select>`, `<input type="checkbox">` или браузерные alert/confirm. Все контролы — `@material/web` (`md-*`) или кастомные компоненты, построенные на токенах M3.
2. **Запрет на чистые `#000000` и `#FFFFFF` для фонов**:
   - Светлая тема использует тональный `surface` (например, `#FEF7FF` / `#F8F9FA` в зависимости от seed), тёмная — тональный `surface` (например, `#141218` / `#111318`).
   - Текст использует `onSurface` и `onSurfaceVariant`, а не чистый чёрный/белый.
3. **Запрет на `box-shadow` / `drop-shadow` для карточек**:
   - Иерархия и глубина строятся **исключительно через Tonal Elevation** (тональные поверхности M3):
     - `--md-sys-color-surface` — основной фон окна
     - `--md-sys-color-surface-container-lowest` — вложенные инпуты / графики
     - `--md-sys-color-surface-container-low` — базовые карточки серверов и секции настроек
     - `--md-sys-color-surface-container` — Navigation Rail, боковые панели
     - `--md-sys-color-surface-container-high` — активные карточки, диалоги, выпадающие меню
     - `--md-sys-color-surface-container-highest` — hover/pressed состояния, снэкбары, чипы

---

## 2. Математика цвета (`@material/material-color-utilities`)

Файл `src/theme/m3Theme.ts` генерирует полную палитру M3 в цветовом пространстве **HCT (Hue, Chroma, Tone)**:

1. **Источник seed-цвета**:
   - Если `theme.useWindowsAccent === true`: вызывается Rust-команда `get_windows_accent_color()` (читает `HKCU\Software\Microsoft\Windows\DWM\AccentColor` или `ColorizationColor`), преобразуется в ARGB.
   - Иначе используется `theme.seedColorHex` (по умолчанию `#6750A4` или `#0B57D0`).
2. **Генерация схемы**:
   - Используется `Hct.fromInt(argbFromHex(seedHex))` и `SchemeTonalSpot(sourceHct, isDark, 0.0)` + `MaterialDynamicColors` из `@material/material-color-utilities`.
   - Это гарантирует точную генерацию всех новых токенов M3 (включая `surfaceDim`, `surfaceBright`, `surfaceContainerLowest..Highest`, `primaryFixed`, `secondaryContainer` и т.д.), которых нет в устаревшем `themeFromSourceColor`.
3. **Инъекция CSS-переменных**:
   Все токены записываются в `document.documentElement.style` с префиксом `--md-sys-color-*` (например, `--md-sys-color-primary`, `--md-sys-color-on-primary-container`, `--md-sys-color-surface-container-low`), что автоматически перекрашивает как кастомные компоненты, так и веб-компоненты `@material/web`.

---

## 3. Кастомный Frameless Titlebar (`TitleBar.ts`)

- Высота: `40px`, фон: `--md-sys-color-surface` (сливается с фоном приложения, без разделительной линии).
- Левая часть: иконка PixelVPN + название + бейдж `UAC` (если запущен с правами администратора для TUN).
- Вся свободная область: атрибут `data-tauri-drag-region` для перетаскивания окна.
- Правая часть: три кастомные M3-кнопки (`md-icon-button` или стилизованные кнопки с `md-ripple`):
  - Свернуть (`remove`)
  - Развернуть / Восстановить (`crop_square` / `filter_none`)
  - Закрыть (`close`) — при наведении тонируется в `--md-sys-color-error-container` и `--md-sys-color-on-error-container`.

---

## 4. Спецификация ключевых компонентов M3

### 4.1. Navigation Rail (`NavRail.ts`)
- Расположение: слева, фиксированная ширина `80px`, фон `--md-sys-color-surface-container`.
- 5 вкладок:
  1. `Главная` (`shield` / `home`)
  2. `Серверы` (`dns` / `public`)
  3. `Маршруты` (`alt_route`)
  4. `Логи` (`terminal`)
  5. `Настройки` (`settings`)
- Активная вкладка:
  - Pill-индикатор размером `56px × 32px`, `border-radius: 16px`, цвет `--md-sys-color-secondary-container`.
  - Иконка внутри pill: `--md-sys-color-on-secondary-container`, плавная анимация оси вариативного шрифта `'FILL' 0 → 1`.
  - Подпись под pill: `label-medium`, цвет `--md-sys-color-on-surface` (для неактивных `--md-sys-color-on-surface-variant`).

### 4.2. Центральная кнопка подключения (`ConnectButton.ts`)
Выполнена в стиле **M3 Expressive / Extended FAB** с морфингом формы и цвета:
- **Состояние `disconnected`**:
  - Форма: скруглённый прямоугольник (`border-radius: 28px`, ширина `220px`, высота `72px`).
  - Цвет: `--md-sys-color-primary-container` / текст `--md-sys-color-on-primary-container`.
  - Текст: «Подключить» + иконка `power_settings_new`.
- **Состояние `connecting` / `disconnecting`**:
  - Morph-анимация: `border-radius` плавно переходит в `36px` (или `16px` / компактный круг `72px × 72px`), отображается `md-circular-progress` (`indeterminate`).
  - Цвет: `--md-sys-color-secondary-container`.
- **Состояние `connected`**:
  - Форма: `border-radius: 16px` (или `20px`, ширина `220px`, высота `72px`).
  - Цвет: `--md-sys-color-primary` / текст `--md-sys-color-on-primary` (или `--md-sys-color-tertiary-container` с пульсирующим внешним кольцом-индикатором).
  - Текст: «Подключено» + таймер сессии.

### 4.3. Segmented Buttons, Filter Chips и Switches
- **Переключатель режима (`System Proxy` / `TUN`)**: M3 Segmented Button (`border: 1px solid var(--md-sys-color-outline)`, `border-radius: 20px`, активный сегмент — `--md-sys-color-secondary-container` с иконкой `check`).
- **Пресеты РФ и фильтры**: `@material/web/chips/filter-chip.js` (`md-filter-chip`) с поддержкой `selected`.
- **Переключатели настроек**: `@material/web/switch/switch.js` (`md-switch` с атрибутом `icons`, отображающим галочку/крестик внутри бегунка).

---

## 5. Типографика и иконография

### 5.1. Шрифты
- Основной шрифт: `'Google Sans', 'Roboto', 'Segoe UI Variable', sans-serif` (подключение локально или через Google Fonts с fallback на `Roboto`).
- Моноширинный шрифт (для логов, IP, портов): `'JetBrains Mono', 'Roboto Mono', monospace`.
- Шкала ролей M3 (CSS-классы):
  - `.type-display-small`: `36px` / line-height `44px` / weight `400`
  - `.type-headline-medium`: `28px` / line-height `36px` / weight `400`
  - `.type-title-medium`: `16px` / line-height `24px` / weight `500` / tracking `0.15px`
  - `.type-body-medium`: `14px` / line-height `20px` / weight `400` / tracking `0.25px`
  - `.type-label-large`: `14px` / line-height `20px` / weight `500` / tracking `0.1px`

### 5.2. Иконки (`Material Symbols Rounded`)
- Подключение вариативного шрифта `Material Symbols Rounded` с осями `FILL` (`0..1`), `wght` (`400`), `GRAD` (`0`), `opsz` (`24`).
- Базовый класс `.m3-icon`:
  ```css
  font-family: 'Material Symbols Rounded';
  font-variation-settings: 'FILL' 0, 'wght' 400, 'GRAD' 0, 'opsz' 24;
  transition: font-variation-settings 200ms cubic-bezier(0.2, 0.0, 0, 1.0);
  ```
- Активное состояние `.m3-icon.filled`:
  ```css
  font-variation-settings: 'FILL' 1, 'wght' 400, 'GRAD' 0, 'opsz' 24;
  ```

---

## 6. Физика анимаций (Motion)

- **Emphasized Decelerate** (появление, раскрытие, смена вкладок, morph кнопки):
  `--md-sys-motion-emphasized-decelerate: cubic-bezier(0.05, 0.7, 0.1, 1.0);`
- **Emphasized Standard** (основные переходы состояния и размеров):
  `--md-sys-motion-emphasized: cubic-bezier(0.2, 0.0, 0, 1.0);`
- **Emphasized Accelerate** (исчезновение, закрытие диалогов):
  `--md-sys-motion-emphasized-accelerate: cubic-bezier(0.3, 0.0, 0.8, 0.15);`
- **Длительности**:
  - `short2`: `100ms` (микро-взаимодействия)
  - `medium2`: `300ms` (переключение табов, чипов, карточек)
  - `long1`: `450ms` (morph-анимация кнопки подключения)
- **Ripple-эффект**: на всех кликабельных карточках и кастомных кнопках обязательно монтируется `<md-ripple></md-ripple>` из `@material/web/ripple/ripple.js`.
