package me.dthuy.jobflow.domain.preferences

/**
 * The 34 provinces since 1 July 2025 (Resolution 202/2025/QH15), each with the names people still type for it: former
 * districts and well-known cities. Merged provinces are in [FORMER_PROVINCES].
 */
internal val PROVINCES: Map<String, List<String>> = mapOf(
    "Hà Nội" to listOf(
        "hanoi", "hn", "ba đình", "hoàn kiếm", "đống đa", "hai bà trưng", "cầu giấy", "thanh xuân", "tây hồ",
        "long biên", "hoàng mai", "hà đông", "nam từ liêm", "bắc từ liêm", "mỹ đình",
    ),
    "TP. Hồ Chí Minh" to listOf(
        "hồ chí minh", "ho chi minh city", "hcm", "hcmc", "tphcm", "tp.hcm", "sài gòn", "saigon", "thủ đức",
        "bình thạnh", "gò vấp", "phú nhuận", "tân bình", "tân phú", "bình tân", "bình chánh", "củ chi", "hóc môn",
        "nhà bè", "cần giờ",
    ) + (1..12).flatMap { listOf("quận $it", "q$it", "district $it") },
    "Huế" to listOf("thừa thiên huế", "hue"),
    "Lai Châu" to emptyList(),
    "Điện Biên" to emptyList(),
    "Sơn La" to emptyList(),
    "Lạng Sơn" to emptyList(),
    "Quảng Ninh" to listOf("hạ long", "halong"),
    "Thanh Hóa" to emptyList(),
    "Nghệ An" to listOf("vinh"),
    "Hà Tĩnh" to emptyList(),
    "Cao Bằng" to emptyList(),
    "Tuyên Quang" to emptyList(),
    "Lào Cai" to listOf("sa pa", "sapa"),
    "Thái Nguyên" to emptyList(),
    "Phú Thọ" to listOf("việt trì"),
    "Bắc Ninh" to emptyList(),
    "Hưng Yên" to emptyList(),
    "Hải Phòng" to emptyList(),
    "Ninh Bình" to emptyList(),
    "Quảng Trị" to emptyList(),
    "Đà Nẵng" to listOf("danang"),
    "Quảng Ngãi" to emptyList(),
    "Gia Lai" to listOf("pleiku"),
    "Khánh Hòa" to listOf("nha trang", "cam ranh"),
    "Lâm Đồng" to listOf("đà lạt", "dalat"),
    "Đắk Lắk" to listOf("buôn ma thuột"),
    "Đồng Nai" to listOf("biên hòa"),
    "Tây Ninh" to emptyList(),
    "Cần Thơ" to emptyList(),
    "Vĩnh Long" to emptyList(),
    "Đồng Tháp" to emptyList(),
    "Cà Mau" to emptyList(),
    "An Giang" to listOf("long xuyên"),
)

/**
 * The 29 provinces merged into another on 1 July 2025, with their cities. Sent as typed, not as the merged province:
 * the server matches a former province to itself and the province it joined, but not to the others merged with it
 * (Bình Dương finds Ho Chi Minh City jobs, not Vũng Tàu ones). Same list as the server's `vocabulary.ts`.
 */
internal val FORMER_PROVINCES: Map<String, List<String>> = mapOf(
    "Bình Dương" to listOf("thủ dầu một", "dĩ an", "thuận an"),
    "Bà Rịa - Vũng Tàu" to listOf("bà rịa vũng tàu", "bà rịa", "vũng tàu", "brvt"),
    "Quảng Nam" to listOf("hội an", "tam kỳ"),
    "Hải Dương" to emptyList(),
    "Sóc Trăng" to emptyList(),
    "Hậu Giang" to emptyList(),
    "Bắc Giang" to emptyList(),
    "Thái Bình" to emptyList(),
    "Hà Nam" to emptyList(),
    "Nam Định" to emptyList(),
    "Vĩnh Phúc" to emptyList(),
    "Hòa Bình" to emptyList(),
    "Bắc Kạn" to emptyList(),
    "Hà Giang" to emptyList(),
    "Yên Bái" to emptyList(),
    "Quảng Bình" to listOf("đồng hới"),
    "Kon Tum" to emptyList(),
    "Bình Định" to listOf("quy nhơn"),
    "Ninh Thuận" to emptyList(),
    "Đắk Nông" to emptyList(),
    "Bình Thuận" to listOf("phan thiết"),
    "Phú Yên" to listOf("tuy hòa"),
    "Bình Phước" to emptyList(),
    "Long An" to emptyList(),
    "Bến Tre" to emptyList(),
    "Trà Vinh" to emptyList(),
    "Tiền Giang" to listOf("mỹ tho"),
    "Bạc Liêu" to emptyList(),
    "Kiên Giang" to listOf("phú quốc"),
)

internal val COUNTRIES: Map<String, List<String>> = mapOf(
    "Việt Nam" to listOf("vietnam", "vn"),
    "Singapore" to emptyList(),
)

/** Values are the contract's `remotePolicies`. */
internal val MODES: Map<String, List<String>> = mapOf(
    "remote" to listOf("từ xa", "làm từ xa", "wfh", "work from home", "làm việc tại nhà", "full remote"),
    "hybrid" to listOf("kết hợp", "bán thời gian tại văn phòng"),
    "onsite" to listOf("on-site", "on site", "tại văn phòng", "văn phòng", "in office", "in-office", "office"),
)

/** Values are the contract's `seniority`. */
internal val LEVELS: Map<String, List<String>> = mapOf(
    "intern" to listOf("internship", "thực tập", "thực tập sinh", "tts"),
    "junior" to listOf("jr", "fresher", "entry level", "entry-level", "mới ra trường", "mới tốt nghiệp"),
    "mid" to listOf("middle", "mid-level", "mid level"),
    "senior" to listOf("sr", "cao cấp"),
    "lead" to listOf("tech lead", "team lead", "trưởng nhóm", "principal"),
    "executive" to listOf("director", "giám đốc", "head of", "trưởng phòng", "cto", "ceo", "cfo", "coo", "vp"),
)

/**
 * Words that make a role: job titles and the skills people put in front of them. Curated, since no Vietnamese job
 * taxonomy exists (ESCO has no Vietnamese labels). A role may also hold unknown words; it is a guess if none is here.
 */
internal val ROLE_WORDS: List<String> = listOf(
    // Vietnamese titles
    "lập trình viên", "kỹ sư", "kỹ thuật viên", "kế toán", "kiểm toán", "y tá", "điều dưỡng", "bác sĩ", "dược sĩ",
    "giáo viên", "giảng viên", "gia sư", "nhân viên", "chuyên viên", "trợ lý", "thư ký", "quản lý", "thợ", "tài xế",
    "lái xe", "đầu bếp", "phụ bếp", "phục vụ", "pha chế", "thu ngân", "bán hàng", "kinh doanh", "nhân sự",
    "tuyển dụng", "hành chính", "lễ tân", "bảo vệ", "thiết kế", "phiên dịch", "biên dịch", "luật sư", "pháp chế",
    "tư vấn", "chăm sóc khách hàng", "thủ kho", "giao hàng", "công nhân", "kiến trúc sư", "nhà phân tích",
    "biên tập viên", "phóng viên", "công nghệ thông tin", "cntt", "dược", "điện", "cơ khí", "xây dựng",
    "may", "hàn", "bánh",
    // English titles
    "developer", "dev", "engineer", "programmer", "designer", "accountant", "auditor", "nurse", "doctor",
    "pharmacist", "teacher", "tutor", "lecturer", "analyst", "manager", "consultant", "specialist", "assistant",
    "officer", "sales", "marketer", "marketing", "recruiter", "hr", "admin", "receptionist", "driver", "chef",
    "cook", "waiter", "barista", "cashier", "tester", "qa", "qc", "devops", "sre", "architect", "scientist",
    "researcher", "writer", "copywriter", "editor", "translator", "interpreter", "lawyer", "leader", "owner",
    "product", "project", "support", "operator", "technician",
    // Skills and fields placed before a title
    "android", "ios", "flutter", "react", "react native", "java", "kotlin", "swift", "python", "golang", "node.js",
    "nodejs", "php", ".net", "net", "c++", "c#", "javascript", "typescript", "frontend", "front-end", "backend",
    "back-end", "fullstack", "full-stack", "mobile", "web", "data", "ai", "ml", "machine learning", "cloud", "aws",
    "sql", "ui", "ux", "game", "embedded", "blockchain", "security", "network", "it", "seo", "content", "logistics",
)

/** Words that carry no part on their own. Trimmed from the ends of a role, never from its middle. */
internal val FILLER: Set<String> = setOf(
    "tim", "kiem", "viec", "lam", "o", "tai", "minh", "toi", "em", "muon", "can", "mot", "va", "hoac", "voi", "cho",
    "luong", "tu", "nganh", "nghe", "cong", "kinh", "nghiem", "nam", "thang", "thanh", "pho", "tinh", "khu", "vuc",
    "job", "jobs", "i", "want", "a", "an", "the", "in", "at", "for", "looking", "find", "work", "as", "and", "or",
    "with", "from", "role", "position", "me", "my", "need", "experience", "year", "years", "city", "province", "based",
)

/** Words that open an exclusion. "không cần" means "does not require" and opens none. */
internal val NEGATIONS: Set<String> = setOf(
    "khong", "ko", "kh", "tru", "chang", "no", "not", "without", "except", "excluding", "avoid", "non",
)

/** Words that close an exclusion's scope, like a comma does. */
internal val CONJUNCTIONS: Set<String> = setOf("va", "nhung", "hoac", "ma", "and", "but", "or")
