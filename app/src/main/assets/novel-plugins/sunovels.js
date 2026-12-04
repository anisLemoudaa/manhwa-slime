const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://sunovels.com";
const CHAPTERS_PER_PAGE = 50;
const PAGE_BATCH_SIZE = 4;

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

function novelUrl(path) {
  return absolute(path).split(/[?#]/)[0].replace(/\/+$/, "");
}

async function loadPage(url) {
  const response = await fetchApi(url);
  if (!response.ok) {
    const note = response.headers.get("x-msl-access-note");
    throw new Error(
      note ? "شمس الروايات منع طلب المصدر (تحقق/حظر وصول)." : `تعذر تحميل شمس الروايات: HTTP ${response.status}`,
    );
  }
  return cheerio.load(await response.text());
}

function nextFlightPayload($) {
  const chunks = [];
  const pattern = /self\.__next_f\.push\(\[1,("(?:\\.|[^"\\])*")\]\)/g;
  $("script").each((_, element) => {
    const script = $(element).text() || "";
    let match;
    while ((match = pattern.exec(script))) {
      try {
        chunks.push(JSON.parse(match[1]));
      } catch (_) {
        // Ignore malformed or unrelated Next.js stream chunks.
      }
    }
  });
  return chunks.join("\n");
}

function embeddedCoverFromNextFlight(payload, href) {
  const path = String(href || "")
    .replace(/^https?:\/\/[^/]+/i, "")
    .split(/[?#]/)[0];
  if (!path) return "";
  const marker = `"href":${JSON.stringify(path)}`;
  let position = payload.indexOf(marker);
  while (position >= 0) {
    const nextHref = payload.indexOf('"href":', position + marker.length);
    const component = payload.slice(position, nextHref < 0 ? position + 1800 : nextHref);
    const source = component.match(/"src":"([^"]+)"/);
    if (source && !/placeholder(?:[./?#]|$)/i.test(source[1])) return source[1];
    position = payload.indexOf(marker, position + marker.length);
  }
  return "";
}

function coverFrom($, anchor, payload, route) {
  const node = $(anchor);
  let image = node.is("img") ? node : node.find("img").first();
  if (!image.length) image = node.closest("li, .novelBox, article").find("img").first();
  const candidates = [
    image.attr("data-src"),
    image.attr("data-lazy-src"),
    image.attr("data-original"),
    image.attr("src"),
  ];
  let source = candidates.find((value) => value && !/placeholder(?:[./?#]|$)/i.test(value));
  if (!source) {
    const href = route || node.attr("href") || node.closest("a[href]").attr("href");
    source = embeddedCoverFromNextFlight(payload || "", href);
  }
  return absolute(source) || null;
}

function novelsFrom($, selector) {
  const items = [];
  const seen = new Set();
  const payload = nextFlightPayload($);
  $(selector).each((_, element) => {
    const anchor = $(element).is("a") ? $(element) : $(element).find("a[href]").first();
    if (!anchor.length) return;
    const href = absolute(anchor.attr("href"));
    const parts = pathSegments(href);
    if (!href.startsWith(BASE) || parts.length !== 2 || parts[0] !== "novel") return;
    if (seen.has(href)) return;
    const name =
      anchor.find("h2, h3, h4, .title, .novel-title").first().text().trim() ||
      anchor.attr("title") ||
      anchor.text().trim();
    if (!name) return;
    seen.add(href);
    items.push({ name, path: href, cover: coverFrom($, anchor, payload, href) });
  });
  return items;
}

function pageCountFrom($) {
  const values = [];
  $(".pagination a, .pagination button, .pagination span, .pagination li").each((_, element) => {
    const text = digits($(element).text().trim());
    if (/^\d+$/.test(text)) values.push(Number(text));
    const attrs = $(element).attr("data-page");
    if (attrs != null && /^\d+$/.test(String(attrs))) values.push(Number(attrs) + 1);
    const href = $(element).attr("href") || "";
    const queryPage = href.match(/[?&]page=(\d+)/i);
    if (queryPage) values.push(Number(queryPage[1]) + 1);
  });
  return Math.max(1, ...values.filter(Number.isFinite));
}

function chaptersFromPage($, novelPath, page, chapters, seen) {
  const rows = $(".chaptersList .list-item");
  rows.each((index, element) => {
    const row = $(element);
    const chapterName = row.find(".chapter-title").first().text().trim() || row.text().trim();
    if (!chapterName) return;
    const number = chapterNumber(chapterName);
    const routeNumber = number === undefined ? page * CHAPTERS_PER_PAGE + index + 1 : number;
    const chapterPath = `${novelPath}/${routeNumber}`;
    if (seen.has(chapterPath)) return;
    seen.add(chapterPath);
    chapters.push({ name: chapterName, path: chapterPath, chapterNumber: number });
  });
}

const plugin = {
  id: "sunovels",
  name: "شمس الروايات",
  site: BASE,
  lang: "ar",
  version: "1.1.0",

  async popularNovels(_page, options) {
    const url = options && options.showLatestNovels ? `${BASE}/library` : `${BASE}/`;
    const $ = await loadPage(url);
    return novelsFrom($, 'a[href*="/novel/"]');
  },

  async searchNovels(query) {
    const $ = await loadPage(`${BASE}/search?title=${encodeURIComponent(String(query || "").trim())}`);
    return novelsFrom($, 'a[href*="/novel/"]');
  },

  async parseNovel(path) {
    const url = novelUrl(path);
    const firstPageUrl = `${url}?activeTab=chapters&page=0`;
    const $ = await loadPage(firstPageUrl);
    const header = $(".novel-header").first();
    if (!header.length) throw new Error("لم أجد صفحة الرواية في شمس الروايات.");
    const name =
      $('meta[property="og:title"]').attr("content") ||
      $("title").first().text().split("|")[0].trim() ||
      header.find("h1").first().text().trim();
    const image = header.find(".cover img, img").first();
    const payload = nextFlightPayload($);
    const totalPages = pageCountFrom($);
    const chapters = [];
    const seen = new Set();
    chaptersFromPage($, url, 0, chapters, seen);

    for (let start = 1; start < totalPages; start += PAGE_BATCH_SIZE) {
      const pages = [];
      for (let page = start; page < Math.min(totalPages, start + PAGE_BATCH_SIZE); page++) pages.push(page);
      const results = await Promise.all(
        pages.map(async (page) => ({ page, $: await loadPage(`${url}?activeTab=chapters&page=${page}`) })),
      );
      results.sort((a, b) => a.page - b.page).forEach(({ page, $: pageDom }) => {
        chaptersFromPage(pageDom, url, page, chapters, seen);
      });
    }

    const genres = header
      .find(".categories a, .categories .tag")
      .toArray()
      .map((element) => $(element).text().trim())
      .filter(Boolean)
      .join(", ");
    const headerText = header.text().trim();
    const status = /مكتمل|مكتملة|Completed/i.test(headerText)
      ? "مكتمل"
      : /مستمر|Ongoing/i.test(headerText)
        ? "مستمر"
        : null;
    return {
      path: url,
      name,
      cover: coverFrom($, image, payload, url),
      summary:
        $(".description, .synopsis, .novel-description").first().text().trim() ||
        $('meta[name="description"]').attr("content") ||
        $('meta[property="og:description"]').attr("content") ||
        null,
      author: header.find(".author").first().text().trim() || null,
      status,
      genres: genres || null,
      chapters,
      totalPages,
    };
  },

  async parseChapter(path) {
    const $ = await loadPage(absolute(path));
    const content = $(".chapter-content").first();
    content.find(".d-none").remove();
    const chapterText = content.text().trim();
    if (/^(?=.*(?:الفصل المطلوب مقفل|جميع الفصول مفتوحة في التطبيق))[\s\S]{0,180}$/.test(chapterText)) {
      throw new Error("أعادت صفحة شمس الروايات إشعار قفل فقط ولم تُرجع نص الفصل. يلزم توفير واجهة القراءة التي يستخدمها الموقع.");
    }
    if (!content.length || !content.html() || !chapterText) {
      throw new Error("تعذر العثور على نص الفصل في شمس الروايات.");
    }
    return content.html();
  },
};

module.exports = plugin;
