<div align="center">

<img src="docs/icon.svg" width="120" alt="">

# Skimmer

**Skim across the keys.**

A gesture keyboard for Android that fixes your words as you flick.<br>
With every emoji up to Unicode 18.

[![Latest release](docs/badge-release.svg)](../../releases)
![Android 8.0 or later](docs/badge-android.svg)
![Free, MIT licence](docs/badge-licence.svg)

**[Download](../../releases)** &nbsp;·&nbsp; **[Guide](GUIDE.md)** &nbsp;·&nbsp; **[Report a problem](../../issues)**

</div>

| Type | Fix | Emoji |
|:-:|:-:|:-:|
| <img src="docs/typing.gif" alt="Typing see you tgere: a flick right turns tgere into there, and a second flick adds a full stop"> | <img src="docs/fixing.gif" alt="Hello there: flick down changes there to here then three, flick up goes back, and two flicks left delete the words"> | <img src="docs/emoji.gif" alt="The emoji panel opens, swipes through categories, searches heart and puts in a red heart"> |
| Tap roughly, flick right. `tgere` becomes `there`. | Flick down for the next word, left to delete. | Swipe categories or search by everyday words. |

| 1. Tap | 2. Flick right | 3. Flick down | 4. Flick left |
|:--|:--|:--|:--|
| Tap close to the letters. | Space, with the word corrected. | Not that word? The next one. | Delete the whole word. |

<p align="center"><code>see you tgere</code> &nbsp;→&nbsp; flick right &nbsp;→&nbsp; <code>see you there</code></p>

> [!NOTE]
> Beta, version 1.12. English only. Tested on Android 17; it should run on Android 8.0 or later.

## Private by design

- **No internet.** Skimmer asks for no permissions at all, so nothing you type can leave the phone.
- **Learning stays local.** The words you use most are counted on the phone, and **Forget what it learned** clears them.
- **No accounts, ads or tracking.**

## Install

Download **Skimmer.apk** from [Releases](../../releases) on your phone and open it.

Android asks before installing apps from outside the Play Store:

1. Tap **Settings** on the warning and allow your browser or Files app to install apps.
2. Go back and tap **Install**.
3. Open **Skimmer** and follow **Get started** to turn the keyboard on.

<details>
<summary>Or build it yourself</summary>

Needs the Android SDK and Java 17 or later (Android Studio has both).

```
git clone https://github.com/jaackflower/skimmer.git
cd skimmer
./gradlew assembleRelease
```

The APK is in `build/outputs/apk/release/`. Without a release key it's unsigned; `./gradlew assembleDebug` gives one you can install straight away.

</details>

## Guide

**[The guide](GUIDE.md)** goes from install to typing without looking in five steps. Every gesture and setting is [on the same page](GUIDE.md#reference).

1. [Install and turn on](GUIDE.md#1-install-and-turn-on)
2. [Type](GUIDE.md#2-type)
3. [Fix a word](GUIDE.md#3-fix-a-word)
4. [Punctuation, numbers and symbols](GUIDE.md#4-punctuation-numbers-and-symbols)
5. [Emoji](GUIDE.md#5-emoji)

## Credits

Built by **[jaackflower](https://github.com/jaackflower)**.

Emoji pictures are [Twemoji](https://github.com/jdecked/twemoji), © Twitter, Inc and other contributors, [CC-BY 4.0](https://creativecommons.org/licenses/by/4.0/).
The English dictionary and word pairs are the [SymSpell](https://github.com/wolfgarbe/SymSpell) frequency lists, © Wolf Garbe, MIT.
Themes include the [Catppuccin](https://github.com/catppuccin/catppuccin), [Nord](https://www.nordtheme.com/), [Rosé Pine](https://rosepinetheme.com/), [Tokyo Night](https://github.com/folke/tokyonight.nvim) and [Dracula](https://draculatheme.com/) palettes, each MIT.
Fonts are [Inter](https://github.com/rsms/inter), [Nunito](https://github.com/googlefonts/nunito), [Work Sans](https://github.com/weiweihuanghuang/Work-Sans), [Literata](https://github.com/googlefonts/literata), [EB Garamond](https://github.com/octaviopardo/EBGaramond12) and [Fraunces](https://github.com/undercasetype/Fraunces), [SIL Open Font License](src/main/assets/fonts/OFL.txt).
Emoji names and search keywords are from [Unicode CLDR](https://cldr.unicode.org/), © Unicode, Inc, [Unicode License V3](tools/emoji-export/cldr/LICENSE).
Skimmer is [MIT licensed](LICENSE).

<details>
<summary>Disclaimer</summary>

Skimmer is beta software, provided as is, without warranty. It doesn't send anything anywhere, but like every keyboard it sees what you type, so read the code if you want to be sure. No liability is accepted for anything typed, corrected or lost.

</details>
