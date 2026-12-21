const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://kolnovel.com";
const MAX_CHAPTER_PAGES = 1000;

function absolute(url) {
  const value = String(url || "").trim();
  if (!value) return "";
  if (/^https?:\/\//i.test(value)) return value;
  if (value.startsWith("//")) return "https:" + value;
  return BASE + (value.startsWith("/") ? value : "/" + value);
}

function pathSegments(url) {
  return String(url || "")
    .replace(/^https?:\/\/[^/]+/i, "")
    .split(/[?#]/)[0]
    .split("/")
    .filter(Boolean);
}

function digits(value) {
  return String(value || "")
    .replace(/[٠-٩]/g, (d) => String("٠١٢٣٤٥٦٧٨٩".indexOf(d)))
    .replace(/[۰-۹]/g, (d) => String("۰۱۲۳۴۵۶۷۸۹".indexOf(d)));
}

function chapterNumber(value) {
  const normalized = digits(value);
  const match =
    normalized.match(/(?:الفصل|فصل|chapter)\s*[:：#-]?\s*(\d+(?:\.\d+)?)/i) ||
    normalized.match(/\d+(?:\.\d+)?/);
  return match ? Number(match[1] || match[0]) : undefined;
}

async function loadPage(url) {
  const response = await fetchApi(url);
  if (!response.ok) {
    const note = response.headers.get("x-msl-access-note");
    throw new Error(
      note ? "ملوك الروايات منع طلب المصدر (تحقق/حظر وصول)." : `تعذر تحميل ملوك الروايات: HTTP ${response.status}`,
    );
  }
  return cheerio.load(await response.text());
}

function coverFrom($, anchor) {
  let image = $(anchor).find("img").first();
  if (!image.length) image = $(anchor).closest(".bs, .bsx, article, li, .sertoimg, .sertothumb").find("img").first();
  return absolute(
    image.attr("data-src") ||
      image.attr("data-lazy-src") ||
      image.attr("data-original") ||
      image.attr("src"),
  ) || null;
}

const JUNK_NAME = /^(?:\s*(?:مستمرة|مكتملة|متوقفة|ongoing|completed|hiatus)\s*|[\s\d.,٠-٩★⭐]+)$/i;

function cleanName(value) {
  return (value || "").replace(/\s+/g, " ").trim();
}

// يختار عنوان العمل من عدة مواضع محتملة ويتجاهل نصوص الحالة والتقييم (مستمرة، 8.5 ...).
function pickName(anchor) {
  const candidates = [
    anchor.attr("title"),
    anchor.find("h2, h3, h4, .tt, .seriestu, .item-title").first().text(),
    anchor.find('[class*="title"], [class*="name"]').first().text(),
    anchor.find("img").first().attr("alt"),
    anchor.find("[title]").first().attr("title"),
  ];
  for (const value of candidates) {
    const text = cleanName(value);
    if (text && !JUNK_NAME.test(text)) return text;
  }
  const rest = cleanName(anchor.text()).replace(/^(?:مستمرة|مكتملة|متوقفة)\s*[\d.]*\s*/, "");
  return JUNK_NAME.test(rest) ? "" : rest;
}

function novelsFrom($, selector) {
  const items = [];
  const seen = new Set();
  $(selector).each((_, element) => {
    const anchor = $(element).is("a") ? $(element) : $(element).find("a[href]").first();
    if (!anchor.length) return;
    const href = absolute(anchor.attr("href"));
    const parts = pathSegments(href);
    if (!href.startsWith(BASE) || parts.length !== 2 || parts[0] !== "series") return;
    if (seen.has(href)) return;
    const name = pickName(anchor);
    if (!name) return;
    seen.add(href);
    items.push({ name, path: href, cover: coverFrom($, anchor) });
  });
  return items;
}

async function loadAllChapters($, novelUrl) {
  const root = $("[data-kol-volume-url][data-kol-volume-nonce][data-kol-series-id]").first();
  const endpoint = absolute(root.attr("data-kol-volume-url"));
  const nonce = root.attr("data-kol-volume-nonce");
  const seriesId = root.attr("data-kol-series-id");
  if (!root.length || !endpoint || !nonce || !seriesId) {
    throw new Error("تعذر العثور على واجهة الفصول الرسمية في صفحة ملوك الروايات.");
  }

  const chapters = [];
  const seen = new Set();
  let totalPages = 1;
  for (let page = 1; page <= totalPages; page++) {
    const params = new URLSearchParams({
      action: "kol_series_volume_chapters",
      nonce,
      series_id: seriesId,
      volume: "__kol_all__",
      page: String(page),
      anchor_id: "",
      search: "",
      order: "asc",
    });
    const response = await fetchApi(`${endpoint}?${params.toString()}`, {
      headers: { Accept: "application/json" },
    });
    if (!response.ok) {
      const note = response.headers.get("x-msl-access-note");
      throw new Error(
        note ? "واجهة فصول ملوك الروايات منعت الطلب (تحقق/حظر وصول)." : `تعذر تحميل فصول ملوك الروايات: HTTP ${response.status}`,
      );
    }
    const payload = await response.json();
    const data = payload && payload.success ? payload.data : null;
    if (!data || typeof data.html !== "string") throw new Error("أعادت واجهة ملوك الروايات استجابة فصول غير صالحة.");
    const reportedPages = Math.max(1, Number(data.pages) || 1);
    if (reportedPages > MAX_CHAPTER_PAGES) throw new Error("تجاوزت قائمة فصول ملوك الروايات الحد الآمن للصفحات.");
    totalPages = Math.max(totalPages, reportedPages);
    const $rows = cheerio.load(data.html);
    $rows(".kol-series-chapter__link[href]").each((_, element) => {
      const anchor = $rows(element);
      const chapterPath = absolute(anchor.attr("href"));
      if (!chapterPath || !chapterPath.startsWith(BASE) || seen.has(chapterPath)) return;
      const numberElement = anchor.is("[data-kol-chapter-number]")
        ? anchor
        : anchor.find("[data-kol-chapter-number]").first();
      const titleElement = anchor.is("[data-kol-chapter-title]")
        ? anchor
        : anchor.find("[data-kol-chapter-title]").first();
      const title =
        titleElement.attr("data-kol-chapter-title") ||
        titleElement.attr("title") ||
        titleElement.text().trim() ||
        anchor.find(".kol-series-chapter__title").first().text().trim();
      const rawNumber = numberElement.attr("data-kol-chapter-number");
      const number = chapterNumber(rawNumber) ?? chapterNumber(title || anchor.text());
      const alreadyNumbered = /^(?:الفصل|فصل|chapter)\s*\d/i.test(digits(title));
      const chapterName = title
        ? number !== undefined && !alreadyNumbered
          ? `فصل ${number} - ${title}`
          : title
        : anchor.text().trim();
      if (!chapterName) return;
      const time = anchor.find("time").first();
      const releaseTime = time.text().trim() || time.attr("datetime");
      seen.add(chapterPath);
      chapters.push({
        name: chapterName,
        path: chapterPath,
        chapterNumber: number ?? chapterNumber(chapterName),
        releaseTime: releaseTime || undefined,
      });
    });
  }
  if (!chapters.length) throw new Error("لم تُعِد واجهة ملوك الروايات أي فصول لهذه الرواية.");
  return chapters;
}

function fieldValue($, label) {
  let result = "";
  $(".kol-series-editorial__meta-row, .kol-series-editorial__meta-item, .sertoinfo .sername").each((_, element) => {
    if (result) return;
    const row = $(element);
    const key = row.find(".kol-series-editorial__meta-label, .label, dt, .sername").first().text().trim() || row.text();
    if (!key.includes(label)) return;
    result = row.find(".kol-series-editorial__meta-value, .value, dd, .serval").first().text().trim();
  });
  return result;
}

const plugin = {
  id: "freekolnovel",
  name: "Free Kol Novel",
  site: BASE,
  lang: "ar",
  version: "1.0.0",

  async popularNovels(page, options) {
    const pageNumber = Math.max(1, Number(page) || 1);
    if (options && options.showLatestNovels) {
      const pagePart = pageNumber > 1 ? `page/${pageNumber}/` : "";
      const $ = await loadPage(`${BASE}/series/${pagePart}?status=&type=&order=update`);
      return novelsFrom($, 'a[href*="/series/"]');
    }
    const $ = await loadPage(`${BASE}/`);
    return novelsFrom($, ".bsx a[href], .bs a[href]");
  },

  async searchNovels(query, page) {
    const pageNumber = Math.max(1, Number(page) || 1);
    const pagePart = pageNumber > 1 ? `page/${pageNumber}/` : "";
    const $ = await loadPage(`${BASE}/${pagePart}?s=${encodeURIComponent(String(query || "").trim())}`);
    return novelsFrom($, 'a[href*="/series/"]');
  },

  async parseNovel(path) {
    const url = absolute(path);
    const $ = await loadPage(url);
    const name =
      $(".kol-series-editorial__title").first().text().trim() ||
      $('meta[property="og:title"]').attr("content") ||
      $("h1").first().text().trim();
    if (!name) throw new Error("لم أجد صفحة الرواية في ملوك الروايات.");
    const image = $(".kol-series-editorial__cover img, .sertothumb img, .sertoimg img").first();
    const chapters = await loadAllChapters($, url);
    const genres = $(".kol-series-editorial__genres a, a[href*='/genre/'], a[href*='/genres/']")
      .toArray()
      .map((element) => $(element).text().trim())
      .filter(Boolean)
      .filter((value, index, values) => values.indexOf(value) === index)
      .join(", ");
    return {
      path: url,
      name,
      cover: absolute(image.attr("data-src") || image.attr("data-lazy-src") || image.attr("src")) || null,
      summary:
        $(".kol-series-editorial__synopsis").first().text().trim() ||
        $(".sersys").first().text().trim() ||
        $('meta[property="og:description"]').attr("content") ||
        null,
      author: fieldValue($, "الكاتب") || fieldValue($, "المؤلف") || null,
      artist: fieldValue($, "المترجم") || null,
      status: $(".kol-series-editorial__status").first().text().trim() || fieldValue($, "الحالة") || null,
      genres: genres || null,
      chapters,
      totalPages: 1,
    };
  },

  async parseChapter(path) {
    const $ = await loadPage(absolute(path));
    const content = $(".epcontent.entry-content").first();
    if (!content.length) throw new Error("تعذر العثور على نص الفصل في ملوك الروايات.");
    content.find(".bottomnav, .jumpnav, .nav-links, script, style, iframe").remove();
    const html = content.html();
    if (!html || !content.text().trim()) throw new Error("الفصل لا يحتوي نصًا قابلًا للعرض.");
    return html;
  },
};

module.exports = plugin;
