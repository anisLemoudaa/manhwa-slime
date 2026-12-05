const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://mknov.com";
const PROTECTED_FONT_FAMILY = "MknovProtected";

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
      note ? "مملكة الروايات منع طلب المصدر (تحقق/حظر وصول)." : `تعذر تحميل مملكة الروايات: HTTP ${response.status}`,
    );
  }
  return cheerio.load(await response.text());
}

function coverFrom($, anchor) {
  let image = $(anchor).find("img").first();
  if (!image.length) image = $(anchor).closest("article, li, div").find("img").first();
  return absolute(
    image.attr("data-src") ||
      image.attr("data-lazy-src") ||
      image.attr("data-original") ||
      image.attr("src"),
  ) || null;
}

function novelsFrom($, selector) {
  const items = [];
  const seen = new Set();
  $(selector).each((_, element) => {
    const anchor = $(element).is("a") ? $(element) : $(element).find("a[href]").first();
    if (!anchor.length) return;
    const href = absolute(anchor.attr("href"));
    const parts = pathSegments(href);
    if (!href.startsWith(BASE) || parts.length !== 2 || parts[0] !== "novel") return;
    if (!/^\d+$/.test(parts[1]) || seen.has(href)) return;
    const name =
      anchor.find("h2, h3, h4, .title, .novel-title").first().text().trim() ||
      anchor.attr("title") ||
      anchor.text().trim();
    if (!name) return;
    seen.add(href);
    items.push({ name, path: href, cover: coverFrom($, anchor) });
  });
  return items;
}

async function libraryWorks(sort, page) {
  const pageNumber = Math.max(1, Number(page) || 1);
  const url = `${BASE}/api/library?limit=30&page=${pageNumber}&sort=${encodeURIComponent(sort)}`;
  const response = await fetchApi(url);
  if (!response.ok) {
    const note = response.headers.get("x-msl-access-note");
    throw new Error(
      note ? "واجهة مكتبة مملكة الروايات رفضت الطلب (تحقق/حظر وصول)." : `تعذر تحميل مكتبة مملكة الروايات: HTTP ${response.status}`,
    );
  }
  const data = await response.json();
  return Array.isArray(data.works) ? data.works : [];
}

function itemFromWork(work) {
  const id = String(work.id || work.slug || "").trim();
  const name = String(work.titleAr || work.title || "").trim();
  if (!/^\d+$/.test(id) || !name) return null;
  return {
    name,
    path: `${BASE}/novel/${id}`,
    cover: absolute(work.image) || null,
  };
}

async function fullChapterIndex(workId) {
  const response = await fetchApi(`${BASE}/api/works/${encodeURIComponent(workId)}/chapters`, {
    headers: { Accept: "application/json" },
  });
  if (!response.ok) {
    const note = response.headers.get("x-msl-access-note");
    throw new Error(
      note ? "واجهة فصول مملكة الروايات رفضت الطلب (تحقق/حظر وصول)." : `تعذر تحميل فصول مملكة الروايات: HTTP ${response.status}`,
    );
  }
  const data = await response.json();
  if (!data || !Array.isArray(data.volumes)) throw new Error("أعادت واجهة مملكة الروايات فهرسًا غير صالح.");
  const chapters = [];
  const seen = new Set();
  data.volumes.forEach((volume) => {
    (Array.isArray(volume.chapters) ? volume.chapters : []).forEach((chapter) => {
      const id = String(chapter.id || "").trim();
      if (!/^\d+$/.test(id) || seen.has(id)) return;
      const title = String(chapter.chapterTitle || "").trim();
      const number = chapter.chapterNumber == null ? chapterNumber(title) : Number(chapter.chapterNumber);
      const name = title || (number == null ? `فصل ${id}` : `الفصل ${number}`);
      seen.add(id);
      chapters.push({
        name,
        path: `${BASE}/novel/${workId}/chapter/${id}`,
        chapterNumber: Number.isFinite(number) ? number : undefined,
        releaseTime: chapter.publishDate || null,
      });
    });
  });
  if (!chapters.length) throw new Error("لم تُعِد واجهة مملكة الروايات أي فصول لهذه الرواية.");
  return chapters;
}

function protectedFontFromPage($) {
  const styleText = $("style")
    .toArray()
    .map((element) => $(element).text())
    .join("\n");
  const rules = styleText.match(/@font-face\s*\{[^}]*\}/gi) || [];
  for (const rule of rules) {
    if (!/ArabicProtected-\d+/i.test(rule)) continue;
    const familyMatch = rule.match(/font-family\s*:\s*["']?([^;"']+)/i);
    const sourceMatch = rule.match(/url\(\s*["']?([^"')\s]+)/i);
    if (!familyMatch || !sourceMatch) continue;
    return {
      family: familyMatch[1].trim(),
      url: absolute(sourceMatch[1]),
    };
  }
  throw new Error("تعذر تحديد خط حماية الفصل الذي يقدمه موقع مملكة الروايات.");
}

async function embeddedProtectedFont($) {
  const font = protectedFontFromPage($);
  if (!font.url.startsWith(BASE + "/fonts/")) throw new Error("رابط خط الفصل غير متوقع.");
  const response = await fetchApi(font.url, { binary: true });
  if (!response.ok) {
    throw new Error(`تعذر تنزيل خط قراءة مملكة الروايات: HTTP ${response.status}`);
  }
  const bytes = await response.arrayBuffer();
  const encoded = Buffer.from(bytes).toString("base64");
  if (!encoded) throw new Error("ملف خط قراءة مملكة الروايات فارغ.");
  return `<style>@font-face{font-family:'${PROTECTED_FONT_FAMILY}';src:url(data:font/woff2;base64,${encoded}) format('woff2');font-display:swap}.mknov-protected{font-family:'${PROTECTED_FONT_FAMILY}',sans-serif!important;white-space:pre-wrap;line-height:2}</style>`;
}

const plugin = {
  id: "mknov",
  name: "مملكة الروايات",
  site: BASE,
  lang: "ar",
  version: "1.1.0",

  async popularNovels(page, options) {
    const sort = options && options.showLatestNovels ? "newest" : "views";
    return (await libraryWorks(sort, page)).map(itemFromWork).filter(Boolean);
  },

  async searchNovels(query, page) {
    const needle = String(query || "").trim().toLocaleLowerCase();
    if (!needle) return [];
    const works = await libraryWorks("views", page);
    return works
      .filter((work) => [work.titleAr, work.title].some((title) => String(title || "").toLocaleLowerCase().includes(needle)))
      .map(itemFromWork)
      .filter(Boolean);
  },

  async parseNovel(path) {
    const url = absolute(path).split(/[?#]/)[0].replace(/\/+$/, "");
    const parts = pathSegments(url);
    const workId = parts[0] === "novel" ? parts[1] : "";
    if (!/^\d+$/.test(workId)) throw new Error("رابط رواية مملكة الروايات غير صالح.");
    const $ = await loadPage(url);
    let schema = {};
    try {
      schema = JSON.parse($('script[type="application/ld+json"]').first().text() || "{}");
    } catch (_) {
      schema = {};
    }
    const name = schema.name || $("main h1").first().text().trim();
    if (!name) throw new Error("لم أجد صفحة الرواية في مملكة الروايات.");
    const rawImage = Array.isArray(schema.image) ? schema.image[0] : schema.image;
    const image = rawImage || $("main img").first().attr("src");
    const author = Array.isArray(schema.author)
      ? schema.author.map((item) => item.name || item).join(", ")
      : schema.author && typeof schema.author === "object"
        ? schema.author.name
        : schema.author;
    return {
      path: url,
      name,
      cover: absolute(image) || null,
      summary: schema.description || null,
      author: author || null,
      genres: Array.isArray(schema.genre) ? schema.genre.join(", ") : schema.genre || null,
      status: null,
      chapters: await fullChapterIndex(workId),
      totalPages: 1,
    };
  },

  async parseChapter(path) {
    const $ = await loadPage(absolute(path));
    const content = $("article .whitespace-pre-wrap").first();
    if (!content.length || !content.html() || !content.text().trim()) {
      throw new Error("تعذر العثور على نص الفصل في مملكة الروايات.");
    }
    content.find("script, iframe").remove();
    const fontStyle = await embeddedProtectedFont($);
    return `${fontStyle}<div class="mknov-protected">${content.html()}</div>`;
  },
};

module.exports = plugin;
