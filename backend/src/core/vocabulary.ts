/**
 * Words the matcher treats as the same: Vietnamese provinces and job-title families.
 * Every entry is folded (see `fold`): lower case, no marks, đ as d.
 */

/**
 * Lower case without marks on Latin letters, so "Hà Nội", "HA NOI" and "ha noi" read the same. "đ" has no
 * decomposition, so it is mapped. Other scripts keep their marks: "ガス" is not "カス".
 */
export function fold(text: string): string {
  return text
    .normalize("NFD")
    .replace(/(\p{Script=Latin})\p{M}+/gu, "$1")
    .normalize("NFC")
    .replace(/[đĐ]/g, "d")
    .toLowerCase();
}

/** Folded, with punctuation as spaces: "TP. Hồ Chí Minh" → "tp ho chi minh". */
export function clean(text: string): string {
  return fold(text).replace(/[^\p{L}\p{N}+#]+/gu, " ").trim();
}

interface Province {
  /** The province as it is now, first its main name. */
  readonly names: readonly string[];
  /** Each former province merged into it on 2025-07-01 (Resolution 202/2025/QH15), with its own names. */
  readonly formerly: readonly (readonly string[])[];
}

/** The 34 provinces and cities since 2025-07-01. */
const PROVINCES: readonly Province[] = [
  { names: ["ho chi minh", "hcm", "hcmc", "tphcm", "sai gon", "saigon"], formerly: [["binh duong"], ["ba ria vung tau", "vung tau", "ba ria", "brvt"]] },
  { names: ["ha noi", "hanoi"], formerly: [] },
  { names: ["da nang"], formerly: [["quang nam"]] },
  { names: ["hai phong"], formerly: [["hai duong"]] },
  { names: ["can tho"], formerly: [["soc trang"], ["hau giang"]] },
  { names: ["hue", "thua thien hue"], formerly: [] },
  { names: ["bac ninh"], formerly: [["bac giang"]] },
  { names: ["hung yen"], formerly: [["thai binh"]] },
  { names: ["ninh binh"], formerly: [["ha nam"], ["nam dinh"]] },
  { names: ["phu tho"], formerly: [["vinh phuc"], ["hoa binh"]] },
  { names: ["thai nguyen"], formerly: [["bac kan"]] },
  { names: ["tuyen quang"], formerly: [["ha giang"]] },
  { names: ["lao cai"], formerly: [["yen bai"]] },
  { names: ["quang ninh"], formerly: [] },
  { names: ["lang son"], formerly: [] },
  { names: ["cao bang"], formerly: [] },
  { names: ["dien bien"], formerly: [] },
  { names: ["lai chau"], formerly: [] },
  { names: ["son la"], formerly: [] },
  { names: ["thanh hoa"], formerly: [] },
  { names: ["nghe an"], formerly: [] },
  { names: ["ha tinh"], formerly: [] },
  { names: ["quang tri"], formerly: [["quang binh"]] },
  { names: ["quang ngai"], formerly: [["kon tum"]] },
  { names: ["gia lai"], formerly: [["binh dinh", "quy nhon"]] },
  { names: ["khanh hoa", "nha trang"], formerly: [["ninh thuan"]] },
  { names: ["lam dong", "da lat", "dalat"], formerly: [["dak nong"], ["binh thuan", "phan thiet"]] },
  { names: ["dak lak", "buon ma thuot"], formerly: [["phu yen"]] },
  { names: ["dong nai", "bien hoa"], formerly: [["binh phuoc"]] },
  { names: ["tay ninh"], formerly: [["long an"]] },
  { names: ["vinh long"], formerly: [["ben tre"], ["tra vinh"]] },
  { names: ["dong thap"], formerly: [["tien giang"]] },
  { names: ["ca mau"], formerly: [["bac lieu"]] },
  { names: ["an giang"], formerly: [["kien giang", "phu quoc"]] }
];

const PLACE_PREFIX = /^(?:tp|thanh pho|tinh|city of|province of)\s+/;
/** Never part of a place's name: "Hà Nội, Việt Nam", "Bangkok Province". */
const NOT_NAME = /(?:\s+(?:province|viet ?nam))+$/;
/** Part of a name elsewhere ("Mexico City"), but not in Vietnam ("Ho Chi Minh City", "Thu Duc City"). */
const CITY = /\s+city$/;

/** "da nang" is also written "danang". */
const withJoined = (names: readonly string[]): string[] => [...new Set(names.flatMap((name) => [name, name.replace(/\s+/g, "")]))];
const squash = (text: string): string => text.replace(/\s+/g, "");

/**
 * The places one location a user typed stands for. A current province also stands for the provinces merged into it;
 * a former province stands for itself and the province it is now part of. Anything else stands for itself.
 */
export function placeNames(location: string): string[] {
  const typed = clean(location).replace(PLACE_PREFIX, "");
  const named = typed.replace(NOT_NAME, "");
  const term = /viet ?nam$/.test(typed) ? named.replace(CITY, "") : named;
  const key = squash(named.replace(CITY, "").replace(NOT_NAME, ""));
  for (const { names, formerly } of PROVINCES) {
    if (names.some((name) => squash(name) === key)) return withJoined([...names, ...formerly.flat()]);
    const former = formerly.find((group) => group.some((name) => squash(name) === key));
    if (former) return withJoined([...former, ...names]);
  }
  return term ? [term] : [];
}

const REGION_NAMES = new Intl.DisplayNames(["en"], { type: "region", fallback: "none" });
/** Not one country, or more often a US place: "Atlanta, Georgia", "Jersey City". */
const NOT_A_COUNTRY = new Set(["EU", "EZ", "UN", "QO", "XA", "XB", "ZZ", "GE", "JE"]);
/** What postings write for a country besides the name the runtime gives it. Cleaned, as `clean` does. */
const COUNTRY_ALIASES: Readonly<Record<string, string>> = {
  usa: "US",
  "u s": "US",
  "u k": "GB",
  "viet nam": "VN",
  "hong kong": "HK",
  macau: "MO",
  turkey: "TR",
  "czech republic": "CZ",
  korea: "KR",
  myanmar: "MM",
  uae: "AE",
  "great britain": "GB",
  england: "GB",
  scotland: "GB",
  "northern ireland": "GB"
};
const US_STATES = new Set("AL AK AZ AR CA CO CT DE FL GA HI ID IL IN IA KS KY LA ME MD MA MI MN MS MO MT NE NV NH NJ NM NY NC ND OH OK OR PA RI SC SD TN TX UT VT VA WA WV WI WY DC".split(" "));

/**
 * Every country's English name, cleaned, with its ISO 3166-1 alpha-2 code, longest name first. A code the runtime
 * renamed ("BU") is skipped.
 */
const COUNTRIES: readonly (readonly [string, string])[] = (() => {
  const letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
  const named: [string, string][] = Object.entries(COUNTRY_ALIASES);
  for (const first of letters) {
    for (const second of letters) {
      const code = first + second;
      const name = REGION_NAMES.of(code);
      if (name && !NOT_A_COUNTRY.has(code) && new Intl.Locale(`und-${code}`).region === code) named.push([clean(name), code]);
    }
  }
  return named.sort(([a], [b]) => b.length - a.length);
})();

/** The countries one place names; none for a town in a US state, whatever it is named after ("Lebanon, NH"). */
function countriesInPlace(place: string): string[] {
  const state = /,\s*([A-Z]{2})\W*$/.exec(place)?.[1];
  if (state && US_STATES.has(state)) return [];
  // "New Mexico" and "New Jersey" are US states, "New England" a US region.
  let text = ` ${clean(place).replace(/new (?:mexico|jersey|england)/g, "")} `;
  const found: string[] = [];
  for (const [name, code] of COUNTRIES) {
    if (!text.includes(` ${name} `)) continue;
    found.push(code);
    // The longest name wins: "Northern Ireland" is not also Ireland.
    text = text.replace(` ${name} `, "  ");
  }
  // Only in capitals: "us" and "uk" are also words.
  if (/\bUSA?\b/.test(place)) found.push("US");
  if (/\bUK\b/.test(place)) found.push("GB");
  return found;
}

/**
 * The countries a posting's location names: "Remote (United States)", "London, UK", "Da Nang, Vietnam". For boards that
 * state no country. A wrong or partial answer hides the job from users elsewhere, so when in doubt it gives none,
 * which the matcher reads as unknown: a place naming no country ("San Francisco, CA", "Remote, Global"), or a list
 * where any place names none ("San Francisco, CA; London, UK").
 */
export function countriesIn(location: string): string[] {
  const places = location.split(/[;|/]|\s+or\s+/i).filter((place) => place.trim()).map(countriesInPlace);
  return places.some((found) => found.length === 0) ? [] : [...new Set(places.flat())];
}

/** Titles of one kind of work; a title naming one names them all. */
const ROLE_FAMILIES: readonly (readonly string[])[] = [
  ["engineer", "developer", "programmer", "dev", "lap trinh vien", "ky su"],
  // Software testing only: "QA" and "QC" alone are as often a factory's or a building site's quality control.
  // Bare "kiem thu" is left out: without marks, "kiểm thử" (testing) reads as "kiêm thủ quỹ" (also cashier).
  ["tester", "test engineer", "sdet", "qa engineer", "qa tester", "qa automation", "automation test", "manual test", "kiem thu vien", "kiem thu phan mem", "ky su kiem thu", "nhan vien kiem thu"],
  ["accountant", "ke toan", "ke toan vien"],
  ["nurse", "dieu duong", "dieu duong vien", "y ta"],
  ["designer", "thiet ke"],
  ["sales", "kinh doanh", "ban hang"],
  ["hr", "human resources", "nhan su"],
  ["recruiter", "talent acquisition", "tuyen dung"],
  ["customer service", "customer support", "cham soc khach hang", "cskh"],
  ["driver", "tai xe", "lai xe"],
  ["teacher", "giao vien"],
  ["data analyst", "phan tich du lieu"],
  ["marketing", "tiep thi"],
  ["translator", "interpreter", "bien dich", "phien dich"]
];

/**
 * How a role a user typed is read: the words that name the work (`family`) and the words that narrow it (`rest`).
 * "Android engineer" is "android" plus any engineer-like title, so "Lập trình viên Android" matches. A role naming
 * no family is one phrase.
 */
export function roleParts(role: string): { readonly rest: string; readonly family: readonly string[] } | null {
  const term = clean(role);
  let best: { member: string; family: readonly string[] } | null = null;
  for (const family of ROLE_FAMILIES) {
    for (const member of family) {
      if (new RegExp(`(?:^|\\s)${member}(?:\\s|$)`).test(term) && (best === null || member.length > best.member.length)) best = { member, family };
    }
  }
  if (best === null) return null;
  const rest = ` ${term} `.replace(` ${best.member} `, " ").trim();
  return { rest, family: best.family };
}
