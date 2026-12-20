import { describe, expect, it } from "vitest";
import { tidyLocation, tidyTitle } from "../src/core/job-text.js";

describe("tidyTitle", () => {
  it("writes a title shouted in capitals in title case, keeping short words such as AI in capitals", () => {
    expect(tidyTitle("JUNIOR AI ENGINEER")).toBe("Junior AI Engineer");
    expect(tidyTitle("SENIOR QA LEAD - HCMC")).toBe("Senior QA Lead - HCMC");
    expect(tidyTitle("IT ENGINEER")).toBe("IT Engineer");
  });

  it("does not take a short English word in a shouted title for an acronym", () => {
    expect(tidyTitle("DON'T SEE THE JOB YOU LOVE? - FRESHER")).toBe("Don't See the Job You Love? - Fresher");
    expect(tidyTitle("SENIOR PHP DEVELOPER - SALARY UP TO $2000")).toBe("Senior PHP Developer - Salary up to $2000");
  });

  it("keeps a word with digits or an underscore as it is", () => {
    expect(tidyTitle("TEST ASSIGNMENT_HLL")).toBe("Test ASSIGNMENT_HLL");
  });

  it("writes a Vietnamese title shouted in capitals as a sentence, since its short words are not acronyms", () => {
    expect(tidyTitle("NHÂN VIÊN KẾ TOÁN")).toBe("Nhân viên kế toán");
    expect(tidyTitle("TUYỂN DỤNG ĐIỀU DƯỠNG")).toBe("Điều dưỡng");
  });

  it("keeps acronyms in a shouted Vietnamese title", () => {
    expect(tidyTitle("KỸ SƯ AI")).toBe("Kỹ sư AI");
    expect(tidyTitle("TRƯỞNG PHÒNG HR")).toBe("Trưởng phòng HR");
    expect(tidyTitle("NHÂN VIÊN IT HELPDESK")).toBe("Nhân viên IT helpdesk");
  });

  it("capitalises the first letter of a shouted word that opens with a bracket or a quote", () => {
    expect(tidyTitle("SOFTWARE ENGINEER (BACKEND)")).toBe("Software Engineer (Backend)");
    expect(tidyTitle('"LEAD" DEVELOPER')).toBe('"Lead" Developer');
  });

  it("keeps a title that is only acronyms, such as HRBP or GTM HRBP", () => {
    expect(tidyTitle("HRBP")).toBe("HRBP");
    expect(tidyTitle("GTM HRBP")).toBe("GTM HRBP");
    expect(tidyTitle("BDR MX")).toBe("BDR MX");
  });

  it("leaves a title in mixed case as it is", () => {
    expect(tidyTitle("Senior Android Engineer (iOS welcome)")).toBe("Senior Android Engineer (iOS welcome)");
    expect(tidyTitle("iOS Developer")).toBe("iOS Developer");
  });

  it("drops a leading hiring word from a Vietnamese title and starts it with a capital", () => {
    expect(tidyTitle("tuyen gap nhan vien xuat nhap khau co kinh nghiem")).toBe("Nhan vien xuat nhap khau co kinh nghiem");
    expect(tidyTitle("tuyen dung nhan vien tu dong hoa")).toBe("Nhan vien tu dong hoa");
    expect(tidyTitle("Tuyển dụng Kế toán nội bộ")).toBe("Kế toán nội bộ");
    expect(tidyTitle("can tuyen lap trinh vien java")).toBe("Lap trinh vien java");
  });

  it("starts a lower-case title with a capital", () => {
    expect(tidyTitle("research and teaching assistant")).toBe("Research and teaching assistant");
  });

  it("keeps a title that is only the hiring word", () => {
    expect(tidyTitle("tuyen dung")).toBe("Tuyen dung");
  });
});

describe("tidyLocation", () => {
  it("drops a part that repeats the one before it", () => {
    expect(tidyLocation("Da Nang, Da Nang, Vietnam")).toBe("Da Nang, Vietnam");
    expect(tidyLocation("Singapore, Singapore")).toBe("Singapore");
  });

  it("keeps different parts and no location", () => {
    expect(tidyLocation("Mountain View, CA")).toBe("Mountain View, CA");
    expect(tidyLocation(null)).toBeNull();
  });
});
