//! Writes the emoji list and its Twemoji pictures for the Android build:
//! `cargo run --release --manifest-path app/tools/emoji-export/Cargo.toml -- app/src/main/assets`
//! emoji.tsv lines: group index, emoji, CLDR name, shortcodes (comma), skin-tone variants (comma),
//! CLDR search keywords (comma).

use std::collections::HashMap;
use std::fs;
use std::io::Write;
use std::path::Path;

use twemoji_assets::png::PngTwemojiAsset;

fn picture(e: &str) -> Option<&'static [u8]> {
    if let Some(a) = PngTwemojiAsset::from_emoji(e) {
        return Some(a);
    }
    let stripped: String = e.chars().filter(|&c| c != '\u{FE0F}').collect();
    PngTwemojiAsset::from_emoji(&stripped).map(|a| -> &'static [u8] { a })
}

fn file_name(e: &str) -> String {
    e.chars().filter(|&c| c != '\u{FE0F}').map(|c| format!("{:x}", c as u32)).collect::<Vec<_>>().join("-") + ".png"
}

/// CLDR's everyday words for each emoji ("laugh", "lol" for 😂), from annotations then derived annotations.
fn keywords() -> HashMap<String, Vec<String>> {
    let dir = Path::new(env!("CARGO_MANIFEST_DIR")).join("cldr");
    let mut out = HashMap::new();
    for (file, root) in [("annotationsDerived.json", "annotationsDerived"), ("annotations.json", "annotations")] {
        let json: serde_json::Value = serde_json::from_str(&fs::read_to_string(dir.join(file)).unwrap()).unwrap();
        for (e, v) in json[root]["annotations"].as_object().unwrap() {
            let Some(words) = v["default"].as_array() else { continue };
            let words = words.iter().map(|w| w.as_str().unwrap().to_lowercase()).collect();
            out.insert(e.replace('\u{FE0F}', ""), words);
        }
    }
    out
}

fn main() {
    let out = std::env::args().nth(1).expect("assets folder");
    let out = Path::new(&out);
    let pics = out.join("twemoji");
    fs::create_dir_all(&pics).unwrap();
    let groups = [
        emojis::Group::SmileysAndEmotion,
        emojis::Group::PeopleAndBody,
        emojis::Group::AnimalsAndNature,
        emojis::Group::FoodAndDrink,
        emojis::Group::TravelAndPlaces,
        emojis::Group::Activities,
        emojis::Group::Objects,
        emojis::Group::Symbols,
        emojis::Group::Flags,
    ];
    let keywords = keywords();
    let mut tsv = fs::File::create(out.join("emoji.tsv")).unwrap();
    let (mut rows, mut images) = (0, 0);
    for e in emojis::iter() {
        let gi = groups.iter().position(|g| *g == e.group()).unwrap_or(0);
        let mut write_pic = |s: &str| {
            if let Some(bytes) = picture(s) {
                fs::write(pics.join(file_name(s)), bytes).unwrap();
                images += 1;
            }
        };
        write_pic(e.as_str());
        let tones: Vec<&str> = e.skin_tones().map(|t| t.skip(1).map(|v| v.as_str()).collect()).unwrap_or_default();
        for t in &tones {
            write_pic(t);
        }
        let codes: Vec<&str> = e.shortcodes().collect();
        let words = keywords.get(&e.as_str().replace('\u{FE0F}', "")).map(|w| w.join(",")).unwrap_or_default();
        writeln!(tsv, "{}\t{}\t{}\t{}\t{}\t{}", gi, e.as_str(), e.name(), codes.join(","), tones.join(","), words).unwrap();
        rows += 1;
    }
    println!("wrote {rows} emoji, {images} pictures, Unicode {}.{}", emojis::UNICODE_VERSION.major(), emojis::UNICODE_VERSION.minor());
}
