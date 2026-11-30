"use strict";

const hmongStandard = "https://vka.vn/bang-tieu-chuan-cho-hmong-coc-duoi/";
const bacHaStandard = "https://vka.vn/006-2019-qd-ct-cong-nhan-tieu-giong-cho-bac-ha-bang-tieu-chuan-cho-bac-ha/";
const songMaStandard = "https://tieuchuan.vsqi.gov.vn/tieuchuan/view?sohieu=TCVN+14241-2%3A2024";
const songMaText = "https://thuvienphapluat.vn/tcvn/nong-nghiep/tcvn-14241-2-2024-giong-cho-noi-phan-2-cho-song-ma-921560.aspx";
const domesticStandards = "https://trungtamnhietdoivietnga.com.vn/hai-tieu-chuan-quoc-gia-dau-tien-ve-giong-cho-ban-dia-viet-nam";
const nativeBreeds = "https://trungtamnhietdoivietnga.com.vn/phat-hanh-tem-buu-chinh-gioi-thieu-4-giong-cho-ban-dia-viet-nam";
const dogCare = "https://www.rspca.org.uk/adviceandwelfare/pets/dogs/health";

const profiles = {
  hmong_bobtail: {
    searchAliases: ["H’Mông Cộc", "Hmông cộc đuôi", "Mông cộc", "Hmong Bobtail"],
    origin: "Miền núi phía Bắc, Việt Nam",
    sizeCategoryId: "medium",
    heightStandard: "Đực 48–54 cm, cái 46–52 cm",
    weightStandard: "Đực 18–26 kg, cái 16–24 kg",
    coatColors: "Đen, nâu đỏ, vàng hoặc vện",
    imageUrl: "https://upload.wikimedia.org/wikipedia/commons/f/fc/Hmong_Bobtail_1.jpg",
    sources: {
      "VKA · Tiêu chuẩn giống": hmongStandard,
      "Trung tâm Nhiệt đới Việt – Nga · Tiêu chuẩn quốc gia": domesticStandards,
      "Ảnh · Stephanie See · Public Domain Mark": "https://commons.wikimedia.org/wiki/File:Hmong_Bobtail_1.jpg",
      "RSPCA · Chăm sóc chung": dogCare
    }
  },
  bac_ha_dog: {
    searchAliases: ["Chó núi Bắc Hà", "Bac Ha Dog", "Vietspitz"],
    origin: "Vùng Bắc Hà và Si Ma Cai, Lào Cai, Việt Nam",
    sizeCategoryId: "medium",
    heightStandard: "Đực 52–58 cm, cái 50–56 cm",
    weightStandard: "Đực 22–28 kg, cái 18–24 kg",
    coatColors: "Trắng, vàng, vện, đen, nâu, xám, đốm hoặc khoang",
    imageUrl: "https://upload.wikimedia.org/wikipedia/commons/0/0a/B%E1%BA%AFc_H%C3%A0_dog_side.jpg",
    sources: {
      "VKA · Tiêu chuẩn giống": bacHaStandard,
      "Ảnh · Public Domain Mark": "https://commons.wikimedia.org/wiki/File:B%E1%BA%AFc_H%C3%A0_dog_side.jpg",
      "RSPCA · Chăm sóc chung": dogCare
    }
  },
  song_ma_dog: {
    name: "Chó Lài Sông Mã",
    searchAliases: ["Chó Sông Mã", "Lài Sông Mã", "Song Ma Dog"],
    origin: "Vùng thượng nguồn sông Mã, Việt Nam",
    sizeCategoryId: "medium",
    heightStandard: "Chó cái hậu bị 42–48 cm tại vai",
    weightStandard: "Chó đực hậu bị từ 16 kg",
    coatColors: "Thân thường xám, xám đen hoặc sẫm. Ngực và bụng thường nhạt hơn.",
    sources: {
      "VSQI · TCVN 14241-2:2024": songMaStandard,
      "TCVN 14241-2:2024 · Nội dung công khai": songMaText,
      "Trung tâm Nhiệt đới Việt – Nga · Giống chó bản địa": nativeBreeds,
      "RSPCA · Chăm sóc chung": dogCare
    }
  }
};

const guides = {
  hmong_bobtail: {
    title: "H’Mông cộc đuôi, giống chó gắn với bản làng miền núi",
    summary: "Thân chắc, tai dựng và chiếc đuôi ngắn bẩm sinh là những nét dễ nhận ra ở chó H’Mông cộc đuôi. Giống chó này gắn với đời sống của người H’Mông ở vùng núi phía Bắc.",
    sections: [
      ["Từ nếp nhà đến đường núi", "Trong các bản làng miền núi, người H’Mông nuôi giống chó này để canh nhà, giữ tài sản và hỗ trợ những chuyến săn. Khi mô tả chuyển động, tiêu chuẩn giống nhắc đến khả năng vượt chướng ngại và di chuyển trên dốc đá. Khả năng làm việc thực tế phụ thuộc vào từng con và cách huấn luyện."],
      ["Quan sát từ tai đến đuôi", "Chiếc đuôi cộc có từ lúc sinh và theo tiêu chuẩn VKA dài tối đa 15 cm. Khi nhìn ngang, có thể quan sát thêm thân đậm chắc, đầu rộng và tai hình tam giác vểnh về trước. Lớp lông ngoài cứng hơn phần lông tơ phía dưới. Đen, nâu đỏ, vàng và vện là những màu được mô tả. Muốn đối chiếu một cá thể, nên xem cả dáng đứng và hồ sơ nguồn gốc."],
      ["Vóc dáng theo giới tính", "Chó đực cao 48–54 cm tại vai và nặng 18–26 kg. Chó cái cao 46–52 cm và nặng 16–24 kg. Đây là khoảng số đo trong tiêu chuẩn VKA. Chó đang lớn và chó trưởng thành có thể trạng khác nhau, nên số đo cần được đọc cùng độ tuổi."],
      ["Sinh hoạt và chăm sóc", "VKA mô tả giống chó này có xu hướng cảnh giác với người lạ. Khi khách đến, nên để chó có chỗ nghỉ và cho làm quen dần ở khoảng cách phù hợp. Duy trì đi dạo vừa sức, tập các tín hiệu đơn giản bằng phần thưởng và kiểm tra lông, bàn chân sau khi đi qua bụi cây hoặc đất đá."]
    ]
  },
  bac_ha_dog: {
    title: "Chó Bắc Hà, bạn đồng hành ở vùng cao Lào Cai",
    summary: "Chó Bắc Hà gắn với đời sống ở Bắc Hà và Si Ma Cai. Tai cụp, lông hai lớp và phần lông dài quanh cổ tạo nên dáng vẻ đặc trưng của giống.",
    sections: [
      ["Từ những chuyến đi rừng đến công việc trông nhà", "Tài liệu của VKA ghi nhận chó Bắc Hà từng theo người dân vùng cao đi rừng và săn bắt. Qua thời gian, vai trò trông nhà, nương rẫy và gia súc trở nên quen thuộc. Khi tiếp xúc với từng con, nên quan sát phản ứng của nó với người lạ và môi trường mới."],
      ["Dáng thân và bộ lông nhìn từ bên", "Bộ lông có lớp trong mềm, dày và lớp ngoài dài hơn. Lông ở cổ, vai và lưng tạo thành bờm, trong khi lông ở đầu và cẳng chân ngắn hơn. Tai cỡ vừa, cụp và có chóp tròn. Đuôi thường cong về phía lưng. Màu lông khá đa dạng, từ trắng, vàng, đen, nâu và xám đến vện, đốm hoặc khoang."],
      ["Số đo ở chó đực và chó cái", "Tiêu chuẩn VKA ghi chó đực cao 52–58 cm ở vai và nặng 22–28 kg. Chó cái cao 50–56 cm và nặng 18–24 kg. Bờm dày có thể khiến phần cổ trông lớn hơn trong ảnh. Góc chụp ngang cho thấy tỷ lệ thân tốt hơn góc nhìn từ trên xuống."],
      ["Chăm bộ lông và tổ chức vận động", "Khi chải, kiểm tra kỹ những vùng dễ rối quanh cổ và sau tai. Sau chuyến đi mưa, lau khô và kiểm tra bàn chân trước khi chó nghỉ. Chọn thời điểm mát để đi dạo và điều chỉnh thời lượng theo nhịp thở, thể trạng và mức quen vận động của từng con."]
    ]
  },
  song_ma_dog: {
    title: "Chó Lài Sông Mã, giống chó bản địa vùng thượng nguồn",
    summary: "Chó Lài Sông Mã gắn với vùng thượng nguồn sông Mã ở phía tây Thanh Hóa. Dáng thân gọn, chân cao, tai dựng và đuôi thường buông xuống là những đặc điểm có thể quan sát.",
    sections: [
      ["Một giống chó gắn với lưu vực sông Mã", "Tư liệu của Trung tâm Nhiệt đới Việt – Nga ghi nhận giống chó này ở một số địa bàn vùng cao phía tây Thanh Hóa và một số bản vùng biên phía Bắc. Trung tâm đã khảo sát phân bố và đặc điểm hình thái tại Thanh Hóa. Hồ sơ tiêu chuẩn quốc gia dùng tên chó Sông Mã và được công bố vào cuối năm 2024."],
      ["Vóc dáng và màu lông", "Chó Sông Mã có chân cao, thân cân đối và tai hình tam giác hướng về trước. Đuôi thường buông, có thể thẳng hoặc hơi cong. Lớp lông ngoài thô, lớp trong mềm và ngắn hơn. Thân và lưng thường sẫm màu, còn ngực và mặt dưới bụng có thể nhạt hơn. Từng đặc điểm nên được quan sát cùng toàn bộ dáng chó."],
      ["Đọc đúng các mốc đo", "Phần tiêu chuẩn công khai ghi chiều cao tại vai của chó cái hậu bị là 42–48 cm và khối lượng của chó đực hậu bị từ 16 kg. Mỗi mốc áp dụng cho một nhóm cá thể cụ thể. Khi xem ảnh, tuổi, giới tính và góc chụp đều ảnh hưởng đến cách nhìn vóc dáng."],
      ["Quan sát và sinh hoạt hằng ngày", "Nếu muốn lưu ảnh để theo dõi, hãy chụp thêm một góc ngang thấy đủ chân và đuôi, rồi chụp chính diện phần đầu. Khi chăm sóc tại nhà, có thể kết hợp đi dạo có dây dắt với trò tìm đồ nhẹ nhàng. Kiểm tra lớp lông và bàn chân sau khi vận động ngoài bãi cỏ hoặc đường đất."]
    ]
  }
};

module.exports = { profiles, guides };
