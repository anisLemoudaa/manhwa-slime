const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://galaxynovels.com";
const MAX_CHAPTER_PAGES = 40;

function absolute(value) {
  const raw = String(value || "").trim();
  if (!raw) return "";
  if (/^https?:\/\//i.test(raw)) return raw;
  if (raw.startsWith("//")) return "https:" + raw;
  return BASE + (raw.startsWith("/") ? raw : "/" + raw);
}

function cleanUrl(value) {
  return absolute(value).split(/[?#]/)[0].replace(/\/+$/, "");
}

function paginationUrl(value) {
  return absolute(value).split("#")[0].replace(/\/+([?])/, "$1");
}

function pathParts(value) {
  return cleanUrl(value).replace(/^https?:\/\/[^/]+/i, "").split("/").filter(Boolean);
}

function digits(value) {
  return String(value || "")
    .replace(/[٠-٩]/g, d => String("٠١٢٣٤٥٦٧٨٩".indexOf(d)))
    .replace(/[۰-۹]/g, d => String("۰۱۲۳۴۵۶۷۸۹".indexOf(d)));
}

function chapterNumber(value) {
  const text = digits(value);
  const match = text.match(/(?:الفصل|فصل|chapter)[\s:#：-]*(\d+(?:\.\d+)?)/i) || text.match(/chapter-(\d+(?:\.\d+)?)/i) || text.match(/\d+(?:\.\d+)?/);
  return match ? Number(match[1] || match[0]) : undefined;
}

function isNovelUrl(value) {
  const parts = pathParts(value);
  return parts.length === 2 && parts[0].toLowerCase() === "novel";
}

function isChapterUrl(value, novelUrl) {
  const url = cleanUrl(value);
  const parts = pathParts(url);
  return url.startsWith(cleanUrl(novelUrl) + "/chapter-") &&
    parts.length >= 3 && parts.length <= 4 &&
    /^chapter-\d+(?:\.\d+)?$/i.test(parts[2]);
}

async function loadPage(url) {
  const response = await fetchApi(url, {
    headers: {
      Accept: "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
      "Accept-Language": "ar,en-US;q=0.8,en;q=0.6",
      Referer: BASE + "/",
    },
  });
  if (!response.ok) {
    const note = response.headers.get("x-msl-access-note");
    throw new Error(note
      ? "مجرة الروايات منعت الوصول (تحقق أمني أو حظر طلبات)."
      : `تعذر تحميل مجرة الروايات: HTTP ${response.status}`);
  }
  return cheerio.load(await response.text());
}

function coverFrom($, anchor) {
  const a = $(anchor);
  let img = a.find("img").first();
  if (!img.length) img = a.closest("article,li,.book-item,.novel-item,.post,.item").find("img").first();
  return absolute(
    img.attr("data-src") || img.attr("data-lazy-src") || img.attr("data-original") || img.attr("src") ||
    a.find("[style*='background-image']").attr("style")?.match(/url\(['\"]?(.*?)['\"]?\)/i)?.[1],
  ) || null;
}

function novelsFrom($, selector) {
  const items = [];
  const seen = new Set();
  $(selector).each((_, element) => {
    const a = $(element).is("a[href]") ? $(element) : $(element).find("a[href]").first();
    if (!a.length) return;
    const href = cleanUrl(a.attr("href"));
    if (!isNovelUrl(href) || seen.has(href)) return;
    const name = a.find("h1,h2,h3,h4,.title,.novel-title,.book-title").first().text().trim() ||
      a.attr("title") || a.attr("aria-label") || a.text().trim();
    if (!name || name.length > 180) return;
    seen.add(href);
    items.push({ name, path: href + "/", cover: coverFrom($, a) });
  });
  return items;
}

function chapterLabel($, anchor, href) {
  const a = $(anchor);
  return a.find("h1,h2,h3,h4,.chapter-title,.title").first().text().trim() ||
    a.attr("title") || a.attr("aria-label") || a.text().trim() ||
    (pathParts(href).slice(-1)[0] || "").replace(/[-_]+/g, " ");
}

function collectChapters($, novelUrl, chapters, seen) {
  $("a[href]").each((_, element) => {
    const a = $(element);
    const href = cleanUrl(a.attr("href"));
    if (!isChapterUrl(href, novelUrl) || seen.has(href)) return;
    const label = chapterLabel($, a, href);
    const number = chapterNumber(href) ?? chapterNumber(label);
    if (number == null) return;
    seen.add(href);
    chapters.push({ name: label || `الفصل ${number}`, path: href + "/", chapterNumber: number });
  });
}

function discoverChapterPages($, novelUrl) {
  const urls = new Set();
  $("a[rel='next'][href],.pagination a[href],.page-numbers[href],a.next[href],a[aria-label*='التالي'][href]").each((_, el) => {
    // Keep query parameters such as ?chapter_page=2; cleanUrl() intentionally removes them.
    const href = paginationUrl($(el).attr("href"));
    if (href.startsWith(cleanUrl(novelUrl)) && !isChapterUrl(href, novelUrl)) urls.add(href);
  });
  return Array.from(urls);
}

function bestContent($) {
  const specificSelectors = [
    "#chapter-content", ".chapter-content", ".reading-content", ".reader-content",
    ".reading-area", ".entry-content", ".chapter-body", ".text-left",
  ];
  for (const selector of specificSelectors) {
    const node = $(selector).first();
    if (node.length && node.text().replace(/\s+/g, " ").trim().length >= 180) return node;
  }

  let best = null;
  let bestLength = 0;
  $("article .content, article, main").each((_, el) => {
    const node = $(el);
    const length = node.text().replace(/\s+/g, " ").trim().length;
    if (length > bestLength) {
      best = node;
      bestLength = length;
    }
  });
  return bestLength >= 180 ? best : null;
}

const plugin = {
  id: "galaxynovels",
  name: "مجرة الروايات",
  site: BASE,
  lang: "ar",
  version: "1.0.0",

  async popularNovels(page, options) {
    const p = Math.max(1, Number(page) || 1);
    const routes = options && options.showLatestNovels
      ? [`${BASE}/novels/page/${p}/?orderby=modified`, `${BASE}/novels/?paged=${p}&orderby=modified`, `${BASE}/novels/page/${p}/`]
      : [`${BASE}/novels/${p > 1 ? `page/${p}/` : ""}`, `${BASE}/novels/?paged=${p}`, `${BASE}/`];
    let lastError;
    for (const url of routes) {
      try {
        const $ = await loadPage(url);
        const items = novelsFrom($, 'a[href*="/novel/"]');
        if (items.length) return items;
        lastError = new Error("لم يعثر مجرة الروايات على أعمال في صفحة المكتبة.");
      } catch (error) { lastError = error; }
    }
    throw lastError || new Error("تعذر تحميل مكتبة مجرة الروايات.");
  },

  async searchNovels(query, page) {
    const q = String(query || "").trim();
    if (!q) return [];
    const p = Math.max(1, Number(page) || 1);
    const routes = [
      `${BASE}/?s=${encodeURIComponent(q)}&paged=${p}`,
      `${BASE}/novels/?s=${encodeURIComponent(q)}&paged=${p}`,
      `${BASE}/?s=${encodeURIComponent(q)}&post_type=novel&paged=${p}`,
    ];
    let lastError;
    for (const url of routes) {
      try {
        const $ = await loadPage(url);
        const items = novelsFrom($, 'a[href*="/novel/"]');
        if (items.length) return items;
        lastError = new Error("لم يعثر مجرة الروايات على روايات مطابقة.");
      } catch (error) { lastError = error; }
    }
    throw lastError || new Error("تعذر البحث في مجرة الروايات.");
  },

  async parseNovel(path) {
    const url = cleanUrl(path);
    if (!isNovelUrl(url)) throw new Error("رابط رواية مجرة الروايات غير صالح.");
    const $ = await loadPage(url + "/");
    const name = $("h1").first().text().trim() || $('meta[property="og:title"]').attr("content") || "";
    if (!name) throw new Error("لم أجد عنوان الرواية في مجرة الروايات.");

    const chapters = [];
    const seen = new Set();
    collectChapters($, url, chapters, seen);

    // Follow explicit chapter-list pagination only. Never invent chapter URLs or chapter numbers.
    const pageUrls = discoverChapterPages($, url);
    for (const pageUrl of pageUrls.slice(0, MAX_CHAPTER_PAGES)) {
      try {
        const page$ = await loadPage(pageUrl);
        collectChapters(page$, url, chapters, seen);
      } catch (_) {
        // Keep the chapters already parsed; the UI can still expose the source's visible list.
      }
    }

    const bodyText = digits($("body").text());
    const totalMatch = bodyText.match(/([\d,٬]+)\s*(?:عدد الفصول|الفصول)/) ||
      bodyText.match(/(?:عدد الفصول|الفصول)\s*[:：]?\s*([\d,٬]+)/);
    const totalCount = totalMatch ? Number(totalMatch[1].replace(/[٬,]/g, "")) : null;
    if (totalCount && chapters.length < totalCount) {
      // A partial chapter list is a source limitation, not a successful complete parse.
      throw new Error(`مجرة الروايات عرضت ${chapters.length} من ${totalCount} فصلًا فقط؛ تعذر تحميل بقية قائمة الفصول.`);
    }

    const description = $(".synopsis,.description,.novel-description,.entry-content").first().text().trim() ||
      $('meta[name="description"]').attr("content") || null;
    const image = $('meta[property="og:image"]').attr("content") || $(".novel-cover img,.book-cover img,main img").first().attr("src");
    const mainText = $("main,.novel-details,.book-details").text();
    return {
      path: url + "/",
      name,
      cover: absolute(image) || null,
      summary: description,
      author: $(".author a,.novel-author a,.author").first().text().trim() || null,
      genres: $("a[href*='/genre/'],a[href*='/category/'],.genres a").toArray().map(el => $(el).text().trim()).filter(Boolean).join(", ") || null,
      status: /مكتملة|مكتمل|completed/i.test(mainText) ? "مكتمل" : /مستمرة|مستمر|ongoing/i.test(mainText) ? "مستمر" : null,
      chapters,
      totalPages: 1,
    };
  },

  async parseChapter(path) {
    const url = cleanUrl(path);
    const parts = pathParts(url);
    if (parts.length < 3 || parts[0] !== "novel" || !/^chapter-\d+(?:\.\d+)?$/i.test(parts[2])) {
      throw new Error("رابط فصل مجرة الروايات غير صالح.");
    }
    const $ = await loadPage(url + "/");
    const content = bestContent($);
    if (!content) throw new Error("لم أستطع تحديد نص الفصل في مجرة الروايات.");
    content.find("script,style,nav,header,footer,button,form,iframe,svg,.comments,.comment-area,.chapter-navigation,.navigation,.ads,.advertisement,.social-share").remove();
    const text = content.text().replace(/\s+/g, " ").trim();
    if (text.length < 180) throw new Error("صفحة الفصل لا تحتوي نصًا كافيًا للقراءة.");
    return content.html();
  },
};

module.exports = plugin;
