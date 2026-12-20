/** Words a Vietnamese posting opens with that say "hiring", not what the job is; with or without marks. */
const HIRING_PREFIX = /^(?:tuyển\s+dụng|tuyen\s+dung|tuyển\s+gấp|tuyen\s+gap|cần\s+tuyển|can\s+tuyen)\s+(?=\S)/iu;
/** Short words a shouted English title is made of that are words, not acronyms: these read lower case mid-title. */
const MINOR = new Set(["A", "AN", "AND", "AS", "AT", "BY", "FOR", "IN", "OF", "ON", "OR", "THE", "TO", "UP", "VIA", "WITH"]);
/** Short words that are words too, written with a capital like any other. */
const SHORT_WORDS = new Set(["ALL", "ANY", "ARE", "BE", "CAN", "DAY", "DO", "GET", "GO", "HOW", "JOB", "NEW", "NO", "NOT", "NOW", "ONE", "OUR", "SEE", "TOP", "TWO", "WE", "WHO", "WHY", "YOU"]);

/** One word of a shouted title: a short or vowel-less word (AI, QA, CTO, HCMC) stays an acronym unless it is a word. */
function calm(word: string, first: boolean): string {
  const letters = word.replace(/[^\p{L}]/gu, "");
  if (!letters || /[\d_]/u.test(word)) return word;
  const capital = capitalise(word.toLocaleLowerCase("en"));
  if (MINOR.has(letters)) return first ? capital : word.toLocaleLowerCase("en");
  if (SHORT_WORDS.has(letters)) return capital;
  return letters.length <= 3 || !/[AEIOUY]/u.test(letters) ? word : capital;
}

/** A letter with a Vietnamese mark (or đ): such a title is written as a sentence, as Vietnamese titles are. */
const isVietnamese = (text: string) => /[đĐ]|\p{M}/u.test(text.normalize("NFD"));
/** Acronyms with a vowel that Vietnamese titles carry. Every Vietnamese word has a vowel, so a vowel-less word is one too. */
const ACRONYMS = new Set(["AI", "API", "AWS", "BA", "BIM", "CAD", "CEO", "CFO", "CIO", "CMO", "COO", "CTO", "ERP", "IOS", "IOT", "IT", "KOC", "KOL", "PO", "QA", "SAP", "SEO", "SEM", "UI", "UX"]);

/** One word of a shouted Vietnamese title, written as part of a sentence: lower case unless it is an acronym. */
function lowerVietnamese(word: string): string {
  const letters = word.replace(/[^\p{L}]/gu, "");
  const acronym = !isVietnamese(word) && (ACRONYMS.has(letters) || (letters !== "" && !/[AEIOUY]/u.test(letters)));
  return acronym ? word : word.toLocaleLowerCase("vi");
}

/** Upper-cases the first letter, which follows a bracket or a quote in "(BACKEND)". */
const capitalise = (text: string) => text.replace(/\p{L}/u, (letter) => letter.toLocaleUpperCase("vi"));

/**
 * Boards write titles their own way: in capitals, or as a lower-case link slug that opens with "tuyen dung". The feed
 * shows them one way. Only the casing and that opening word change, never the words, so matching reads the same title.
 */
export function tidyTitle(title: string): string {
  let tidy = title.trim();
  // A title with no lower-case letter and at least one long word is shouted; one of only short words is acronyms.
  if (!/\p{Ll}/u.test(tidy) && isVietnamese(tidy)) {
    tidy = tidy.split(/(\s+)/).map(lowerVietnamese).join("");
  } else if (!/\p{Ll}/u.test(tidy) && /\p{Lu}{4,}/u.test(tidy) && tidy.split(/\s+/).some((word) => word.length > 4)) {
    tidy = tidy
      .split(/(\s+)/)
      .map((word, i) => calm(word, i === 0))
      .join("");
  }
  tidy = tidy.replace(HIRING_PREFIX, "");
  // The title starts with a capital, unless its first word is a brand cased on purpose: "iOS", "eBay".
  return /^\S*\p{Ll}\p{Lu}/u.test(tidy) ? tidy : capitalise(tidy);
}

/** "Da Nang, Da Nang, Vietnam" names the city twice, once as its province: the repeat goes. */
export function tidyLocation(location: string | null): string | null {
  if (location === null) return null;
  const parts = location.split(",").map((part) => part.trim());
  return parts.filter((part, i) => i === 0 || part.toLocaleLowerCase("vi") !== parts[i - 1]?.toLocaleLowerCase("vi")).join(", ");
}
