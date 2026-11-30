"use strict";

const writtenGuides = require("./breed-editorial");
const { guides: vietnameseGuides } = require("./vietnamese-breeds");
const breedPhotos = {
  poodle: { imageUrl: "https://upload.wikimedia.org/wikipedia/commons/d/d2/Blue-Standard-Poodle.jpg" },
  newfoundland: { imageUrl: "https://thumb.wikimedia.org/wikipedia/commons/thumb/5/51/201210071658d.jpg/500px-201210071658d.jpg" },
  cane_corso: { imageUrl: "https://upload.wikimedia.org/wikipedia/commons/d/d9/FINLEY_DE_LA_MIRAGE_DE_TORRELLAS_01.jpg" },
  fci_211: {
    imageUrl: "https://upload.wikimedia.org/wikipedia/commons/6/69/Canadian_Eskimo_Dog.jpg",
    sources: { "Ảnh · Exhaustfumes · Phạm vi công cộng": "https://commons.wikimedia.org/wiki/File:Canadian_Eskimo_Dog.jpg" }
  }
};
const verifiedSmallerImages = new Set([
  "affenpinscher", "basset_hound", "bullmastiff", "cocker_spaniel",
  "papillon", "staffordshire_bullterrier", "toy_poodle", "yorkshire_terrier"
]);

function cleanCopy(text = "") {
  return text.replace(/ \(danh mục FCI\)| trong danh mục FCI/g, "")
    .replace(/\. Xuất xứ theo nguồn tham khảo: ([^.]+)\.?$/u, ". Giống chó này có nguồn gốc từ $1.")
    .replace("FCI phân loại ba cỡ và ba kiểu lông.", "Giống này có ba cỡ và ba kiểu lông.")
    .trim();
}

const dachshundAkc = "https://www.akc.org/dog-breeds/dachshund/";
const dachshundPhoto = "https://thumb.wikimedia.org/wikipedia/commons/thumb/f/f5/Dackel_Stanard_Rot.jpg/500px-Dackel_Stanard_Rot.jpg";
const editorial = {
  dachshund: {
    imageUrl: dachshundPhoto,
    paragraphs: [
      "Dachshund, còn gọi là Teckel hoặc chó lạp xưởng, có nguồn gốc ở Đức. Thân dài, chân ngắn và tai rủ là những đặc điểm dễ quan sát. Giống này từng được lai tạo để săn dưới đất và cũng được sử dụng trong các công việc săn trên mặt đất.",
      "Tiêu chuẩn quốc tế phân biệt ba cỡ dựa trên vòng ngực và ba kiểu lông gồm lông ngắn, lông dài và lông cứng. Số đo tham khảo của AKC dùng hai nhóm cỡ, vì vậy nên xem tên nhóm trước khi đối chiếu vóc dáng của một cá thể.",
      "Dachshund nhanh nhẹn, cảnh giác và có thể tự quyết khi làm việc. Khi nuôi tại nhà, nên cho đi dạo vừa sức, duy trì cân nặng phù hợp và hạn chế thói quen nhảy từ chỗ cao. Cách chải lông phụ thuộc kiểu lông của từng con."
    ],
    sources: {
      "FCI · Tiêu chuẩn Dachshund": "https://www.fci.be/en/nomenclature/DACHSHUND-148.html",
      "AKC · Đặc điểm và chăm sóc": dachshundAkc,
      "Ảnh · Karo98765 · CC BY-SA 4.0 (đổi kích thước)": "https://commons.wikimedia.org/wiki/File:Dackel_Stanard_Rot.jpg",
      "Giấy phép ảnh": "https://creativecommons.org/licenses/by-sa/4.0/"
    }
  },
  golden_retriever: {
    paragraphs: [
      "Golden Retriever là giống chó tha mồi phát triển tại Scotland. Chúng được chọn để tìm và mang mồi về, kể cả khi phải làm việc dưới nước. Bộ lông hai lớp có các sắc vàng và thường có lông dài hơn ở ngực, chân sau và đuôi.",
      "Golden Retriever được biết đến với tính thân thiện và sự hợp tác với người hướng dẫn. Ngoài săn tha mồi, giống này còn tham gia các hoạt động như thi vâng lời, tìm kiếm cứu hộ và hỗ trợ người khiếm thị. Tính khí thực tế vẫn khác nhau giữa từng cá thể."
    ],
    sources: { "AKC · Golden Retriever": "https://www.akc.org/dog-breeds/golden-retriever/" }
  },
  shiba_inu: {
    paragraphs: [
      "Shiba Inu là giống chó của Nhật Bản từng được dùng để săn thú nhỏ. Chúng có vóc dáng gọn, cơ bắp, tai dựng và đuôi thường cong trên lưng. Bộ lông hai lớp gồm lớp ngoài thô hơn và lớp lông tơ mềm.",
      "Shiba Inu thường cảnh giác và hoạt bát. Nên cho chó làm quen dần với người, âm thanh và môi trường mới. Khi ra ngoài, dây dắt phù hợp giúp kiểm soát những tình huống chó đuổi theo vật chuyển động."
    ],
    sources: { "AKC · Shiba Inu": "https://www.akc.org/dog-breeds/shiba-inu/" }
  }
};

function range(min, max, unit) {
  if (min != null && max != null) return `${min}–${max} ${unit}`;
  if (min != null) return `từ ${min} ${unit}`;
  if (max != null) return `đến ${max} ${unit}`;
  return null;
}

function facts(dog) {
  const entries = [
    ["Xuất xứ", dog.origin],
    ["Cân nặng", dog.weightStandard || range(dog.minWeightKg, dog.maxWeightKg, "kg")],
    ["Chiều cao", dog.heightStandard || range(dog.minHeightCm, dog.maxHeightCm, "cm")],
    ["Tuổi thọ", dog.lifespanReference || (dog.lifespanMedianYears != null
      ? `${String(dog.lifespanMedianYears).replace(".", ",")} năm (trung vị trong nghiên cứu)`
      : range(dog.minLifespanYears, dog.maxLifespanYears, "năm"))],
    ["Màu lông", dog.coatColors]
  ];
  return entries.filter(([, value]) => value).map(([label, value]) => `${label}: ${value}`).join("\n");
}

function legacyBreedGuideDocuments(dogs) {
  return dogs.flatMap(([key, dog]) => {
    const breedId = key.slice("dogs/".length);
    if (!Object.keys(dog.sources ?? {}).length) return [];
    const edited = editorial[breedId];
    const id = `breed_${breedId}`;
    const introduction = edited?.paragraphs.slice(0, 2).join("\n\n") || dog.description;
    const measurements = facts(dog);
    const sections = [
      ["Nguồn gốc và đặc điểm", introduction],
      ["Thông tin theo tiêu chuẩn", measurements],
      ["Chăm sóc", edited?.paragraphs[2]]
    ].filter(([, body]) => body);
    const words = sections.map(([, body]) => body).join(" ").trim().split(/\s+/).length;
    return [[`articles/${id}`, {
      title: `Tìm hiểu ${dog.name}`,
      summary: dog.summary || dog.description,
      categoryId: "breeds",
      breedId,
      ...((edited?.imageUrl || dog.imageUrl) ? { imageUrl: edited?.imageUrl || dog.imageUrl } : {}),
      publishedAt: "28/11/2026",
      readMinutes: Math.max(1, Math.ceil(words / 180)),
      sources: { ...dog.sources, ...edited?.sources }
    }], ...sections.map(([heading, body], index) => [
      `articleSections/${id}_${index + 1}`, { articleId: id, sortIndex: index + 1, heading, body }
    ])];
  });
}

function articleMeasurements(dog) {
  const height = dog.heightStandard || range(dog.minHeightCm, dog.maxHeightCm, "cm");
  const weight = dog.weightStandard || range(dog.minWeightKg, dog.maxWeightKg, "kg");
  const observations = [
    height && `Về chiều cao, hồ sơ ghi nhận mức ${height.toLocaleLowerCase("vi")}. Chiều cao của chó được đo đến vai, nên ảnh chụp từ trên xuống sẽ khó dùng để ước lượng.`,
    weight && `Cân nặng điển hình được ghi là ${weight.toLocaleLowerCase("vi")}. Mức này giúp hình dung vóc dáng trưởng thành; cân nặng phù hợp của từng con còn tùy vào thể trạng.`,
    dog.coatColors && `Khi quan sát bộ lông, có thể đối chiếu với các mô tả sau: ${cleanCopy(dog.coatColors).replace(/^FCI có/, "Có").trim().replace(/\.*$/, ".")}`,
    dog.lifespanMedianYears != null
      ? `Trong nghiên cứu tại Anh, tuổi thọ trung vị của giống là ${String(dog.lifespanMedianYears).replace(".", ",")} năm. Tuổi thọ của từng con có thể khác mức thống kê này.`
      : dog.lifespanReference && `Mốc tuổi thọ được ghi nhận là ${dog.lifespanReference.toLocaleLowerCase("vi")}.`
  ].filter(Boolean);
  return observations.join("\n\n");
}

function breedProfile(breedId, dog, legacyVietnamese) {
  const custom = writtenGuides[breedId] || (!legacyVietnamese && vietnameseGuides[breedId]);
  const edited = editorial[breedId];
  const photo = breedPhotos[breedId];
  const origin = cleanCopy(dog.origin);
  const registryOnly = /^Giống (được |chó bản địa có tiêu chuẩn)/.test(dog.description);
  const summary = custom?.summary || edited?.paragraphs[0] || (registryOnly
    ? `${dog.name} là giống chó${origin ? ` có xuất xứ từ ${origin}` : ""}.`
    : cleanCopy(dog.catalogNote || dog.summary || dog.description));
  const measurements = articleMeasurements(dog);
  const sections = custom?.sections || [
    edited && ["Lịch sử và đặc điểm nhận biết", edited.paragraphs.slice(0, 2).join("\n\n")],
    !edited && !measurements && ["Hồ sơ giống chó",
      origin ? "Hồ sơ hiện có thông tin về quê hương của giống. Các số đo và đặc điểm chăm sóc sẽ được bổ sung khi có tài liệu riêng cho giống này." : summary],
    !edited && !measurements && origin && ["Nguồn gốc", `Quê hương của ${dog.name} là ${origin}.`],
    measurements && ["Vóc dáng, bộ lông và tuổi thọ", measurements],
    edited?.paragraphs[2] && ["Sinh hoạt và chăm sóc", edited.paragraphs[2]],
    !edited && measurements && ["Quan sát khi gặp ngoài đời",
      "Hãy bắt đầu từ dáng người: nhìn ngang để thấy tỷ lệ giữa chiều dài thân và chiều cao, sau đó quan sát tai, đuôi và kết cấu lông. Tuổi, kiểu tỉa lông và góc chụp đều có thể làm cùng một giống trông khác nhau. Một tấm ảnh rõ chỉ hỗ trợ so sánh ngoại hình; khi cần xác định gia phả, nên đối chiếu hồ sơ của chú chó."]
  ].filter(Boolean);
  return {
    summary, sections, custom, origin,
    imageUrl: photo?.imageUrl || edited?.imageUrl || (verifiedSmallerImages.has(breedId)
      ? dog.imageUrl?.replace(/\/\d+px-/, "/500px-") : dog.imageUrl),
    sources: { ...dog.sources, ...edited?.sources, ...custom?.sources, ...photo?.sources }
  };
}

function breedGuideDocuments(dogs, legacyVietnamese = false) {
  return dogs.flatMap(([key, dog]) => {
    if (!Object.keys(dog.sources ?? {}).length) return [];
    const breedId = key.slice("dogs/".length);
    const profile = breedProfile(breedId, dog, legacyVietnamese);
    const id = `breed_${breedId}`;
    const sections = profile.sections;
    const words = [profile.summary, ...sections.map(([, body]) => body)]
      .join(" ").trim().split(/\s+/).length;
    return [[`articles/${id}`, {
      title: profile.custom?.title || `Tìm hiểu ${dog.name}`,
      summary: profile.summary,
      categoryId: "breeds",
      breedId,
      ...(profile.imageUrl ? { imageUrl: profile.imageUrl } : {}),
      publishedAt: "28/11/2026",
      readMinutes: Math.max(1, Math.ceil(words / 160)),
      sources: profile.sources
    }], ...sections.map(([heading, body], index) => [
      `articleSections/${id}_${index + 1}`, { articleId: id, sortIndex: index + 1, heading, body }
    ])];
  });
}

function editorialBreedDocuments(dogs, legacy = false, legacyVietnamese = false) {
  const profiles = Object.entries(editorial).map(([id, guide]) => [
    `dogs/${id}`, { longDescription: guide.paragraphs.join("\n\n"), sources: guide.sources,
      ...(guide.imageUrl ? { imageUrl: guide.imageUrl } : {}) }
  ]);
  const oldProfiles = new Map(profiles);
  const dogProfiles = dogs.map(([key, dog]) => {
    const profile = breedProfile(key.slice("dogs/".length), dog, legacyVietnamese);
    return [key, legacy ? { ...dog, ...oldProfiles.get(key), sources: dog.sources } : {
      ...dog,
      description: profile.summary,
      summary: profile.summary,
      ...(profile.origin ? { origin: profile.origin } : {}),
      ...(profile.imageUrl ? { imageUrl: profile.imageUrl } : {}),
      ...(profile.custom || profile.sections.length > 1
        ? { longDescription: [profile.summary, ...profile.sections.map(([, body]) => body)
          .map(body => body.startsWith(profile.summary) ? body.slice(profile.summary.length).trim() : body)
          .filter(Boolean)].join("\n\n") }
        : {}),
      sources: profile.sources
    }];
  });
  return [...dogProfiles,
    ["dogTraits/dachshund_catalog_active", { dogId: "dachshund", traitId: "active",
      description: "Nhanh nhẹn và cảnh giác. Dáng thấp giúp di chuyển khi làm việc dưới đất.", sortOrder: 0, sourceUrl: dachshundAkc }],
    ["dogTraits/dachshund_catalog_independent", { dogId: "dachshund", traitId: "independent",
      description: "Có thể chủ động tự quyết, một đặc điểm của giống từng được chọn để săn dưới đất.", sortOrder: 1, sourceUrl: dachshundAkc }],
    ["dogCareTips/dachshund_catalog_grooming", { dogId: "dachshund", careTipId: "grooming",
      description: "Lông dài thường cần chải kỹ hơn. Chọn cách chăm sóc phù hợp với kiểu lông ngắn, dài hoặc cứng.",
      sortOrder: 0, sourceUrl: dachshundAkc }],
    ["dogCareTips/dachshund_catalog_exercise", { dogId: "dachshund", careTipId: "exercise",
      description: "Đi dạo đều và vừa sức. Hạn chế nhảy khỏi đồ nội thất và chạy lên xuống cầu thang.",
      sortOrder: 1, sourceUrl: dachshundAkc }]
  ];
}

module.exports = { breedGuideDocuments, editorialBreedDocuments, legacyBreedGuideDocuments };
