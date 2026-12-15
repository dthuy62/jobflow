package me.dthuy.jobflow.domain.preferences

/**
 * The 34 provinces since 1 July 2025 (Resolution 202/2025/QH15), each with the names people still type: the provinces
 * merged into it and well-known former districts. A legacy name resolves to the province it now belongs to.
 */
internal val PROVINCES: Map<String, List<String>> = mapOf(
    "Hà Nội" to listOf(
        "hanoi", "hn", "ba đình", "hoàn kiếm", "đống đa", "hai bà trưng", "cầu giấy", "thanh xuân", "tây hồ",
        "long biên", "hoàng mai", "hà đông", "nam từ liêm", "bắc từ liêm", "mỹ đình",
    ),
    "TP. Hồ Chí Minh" to listOf(
        "hồ chí minh", "ho chi minh city", "hcm", "hcmc", "tphcm", "tp.hcm", "sài gòn", "saigon", "thủ đức",
        "bình thạnh", "gò vấp", "phú nhuận", "tân bình", "tân phú", "bình tân", "bình chánh", "củ chi", "hóc môn",
        "nhà bè", "cần giờ", "bình dương", "thủ dầu một", "dĩ an", "thuận an", "bà rịa", "vũng tàu",
        "bà rịa vũng tàu", "brvt",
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
    "Tuyên Quang" to listOf("hà giang"),
    "Lào Cai" to listOf("yên bái", "sa pa", "sapa"),
    "Thái Nguyên" to listOf("bắc kạn"),
    "Phú Thọ" to listOf("vĩnh phúc", "hòa bình", "việt trì"),
    "Bắc Ninh" to listOf("bắc giang"),
    "Hưng Yên" to listOf("thái bình"),
    "Hải Phòng" to listOf("hải dương"),
    "Ninh Bình" to listOf("hà nam", "nam định"),
    "Quảng Trị" to listOf("quảng bình", "đồng hới"),
    "Đà Nẵng" to listOf("danang", "quảng nam", "hội an", "tam kỳ"),
    "Quảng Ngãi" to listOf("kon tum"),
    "Gia Lai" to listOf("bình định", "quy nhơn", "pleiku"),
    "Khánh Hòa" to listOf("ninh thuận", "nha trang", "cam ranh"),
    "Lâm Đồng" to listOf("đắk nông", "bình thuận", "đà lạt", "dalat", "phan thiết"),
    "Đắk Lắk" to listOf("phú yên", "buôn ma thuột", "tuy hòa"),
    "Đồng Nai" to listOf("bình phước", "biên hòa"),
    "Tây Ninh" to listOf("long an"),
    "Cần Thơ" to listOf("sóc trăng", "hậu giang"),
    "Vĩnh Long" to listOf("bến tre", "trà vinh"),
    "Đồng Tháp" to listOf("tiền giang", "mỹ tho"),
    "Cà Mau" to listOf("bạc liêu"),
    "An Giang" to listOf("kiên giang", "phú quốc", "long xuyên"),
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
