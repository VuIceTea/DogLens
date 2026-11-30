"use strict";

const fci = require("./fci-breeds.json");
const verifiedBreeds = require("./verified-breeds.json");
const { profiles, guides } = require("./vietnamese-breeds");

const akcDachshund = "https://www.akc.org/dog-breeds/dachshund/";
const akcRegistry = "https://www.akc.org/press-center/articles-resources/facts-and-stats/breeds-year-recognized/";
const dachshund = {
  name: "Dachshund (Chó lạp xưởng)",
  origin: "Đức",
  description: "Giống chó săn thân dài, chân ngắn có nguồn gốc tại Đức. FCI phân loại ba cỡ và ba kiểu lông.",
  heightStandard: "Khoảng 20–23 cm (chuẩn), 13–15 cm (mini, AKC)",
  weightStandard: "Khoảng 7,3–14,5 kg (chuẩn), tối đa 5 kg (mini, AKC)",
  minLifespanYears: 12,
  maxLifespanYears: 16,
  searchAliases: ["Teckel", "Dackel", "chó lạp xưởng", "cho lap xuong"]
};

const additionalAkcBreeds = [
  ["toy_fox_terrier", "Toy Fox Terrier"],
  ["boykin_spaniel", "Boykin Spaniel"],
  ["chinook", "Chinook"],
  ["rat_terrier", "Rat Terrier"],
  ["american_hairless_terrier", "American Hairless Terrier"],
  ["teddy_roosevelt_terrier", "Teddy Roosevelt Terrier"]
];

const vietnameseBreeds = [
  ["phu_quoc_ridgeback", "Chó Xoáy Phú Quốc", ["Chó Phú Quốc", "Phu Quoc Ridgeback"],
    "https://vka.vn/bang-tieu-chuan-cho-phu-quoc-so-001-vn-04-10-2023-do-vka-ban-hanh/"],
  ["hmong_bobtail", "Chó H’Mông Cộc Đuôi", ["H’Mông Cộc", "Hmong Bobtail"],
    "https://vka.vn/bang-tieu-chuan-cho-hmong-coc-duoi/"],
  ["bac_ha_dog", "Chó Bắc Hà", ["Chó núi Bắc Hà", "Bac Ha Dog"],
    "https://vka.vn/006-2019-qd-ct-cong-nhan-tieu-giong-cho-bac-ha-bang-tieu-chuan-cho-bac-ha/"]
];

function worldwideBreedDocuments(existingDogIds, legacyVietnamese = false) {
  const coveredFci = new Set();
  for (const breed of Object.values(verifiedBreeds)) {
    const source = breed.sources["FCI · Danh mục và xuất xứ"];
    const number = source?.match(/-(\d+)\.html$/i)?.[1];
    if (number) coveredFci.add(Number(number));
  }

  const added = fci.filter(({ number }) => !coveredFci.has(number)).map((breed) => {
    const isDachshund = breed.number === 148;
    return {
      id: isDachshund ? "dachshund" : `fci_${breed.number}`,
      name: breed.name,
      description: breed.status === "provisional"
        ? "Giống được FCI công nhận tạm thời."
        : "Giống được FCI công nhận chính thức.",
      ...(breed.country ? { origin: breed.country } : {}),
      searchAliases: breed.aliases ?? [],
      fciNumber: breed.number,
      fciStatus: breed.status,
      ...(breed.group ? { fciGroup: breed.group } : {}),
      ...(isDachshund ? dachshund : {}),
      sources: {
        "FCI · Danh mục và xuất xứ": breed.url,
        ...(breed.standardUrl ? { "FCI · Tiêu chuẩn giống": breed.standardUrl } : {}),
        ...(isDachshund ? { "AKC · Tầm vóc và tuổi thọ tham khảo": akcDachshund } : {})
      }
    };
  });

  for (const [id, name] of additionalAkcBreeds) {
    added.push({ id, name, description: "Giống được AKC công nhận.",
      sources: { "AKC · Danh mục giống": akcRegistry } });
  }
  for (const [id, name, searchAliases, url] of vietnameseBreeds) {
    added.push({ id, name, searchAliases, origin: "Việt Nam", description: "Giống chó bản địa có tiêu chuẩn do VKA ban hành.",
      sources: { "VKA · Tiêu chuẩn giống": url } });
  }
  if (!legacyVietnamese) added.push({ id: "song_ma_dog" });

  return added
    .map(dog => !legacyVietnamese && profiles[dog.id]
      ? { ...dog, ...profiles[dog.id], description: guides[dog.id].summary } : dog)
    .filter(({ id }) => !existingDogIds.has(id))
    .sort((first, second) => first.name.localeCompare(second.name, "vi"))
    .map(({ id, ...dog }, index) => [`dogs/${id}`, { sizeCategoryId: "unknown", sortOrder: 10_000 + index, ...dog }]);
}

module.exports = { worldwideBreedDocuments };
