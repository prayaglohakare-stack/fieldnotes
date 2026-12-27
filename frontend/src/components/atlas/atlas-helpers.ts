import type { District, DistrictKind } from "@/lib/types";

export interface DistrictPalette {
  bodyHex: string;
  topHex: string;
  emissiveHex: string;
  badgeClass: string;
  label: string;
}

export const DISTRICT_PALETTE: Record<DistrictKind, DistrictPalette> = {
  SOURCE: {
    bodyHex: "#274744",
    topHex: "#4d8a82",
    emissiveHex: "#1c3c39",
    badgeClass: "border-[#5ca49a]/40 bg-[#5ca49a]/12 text-[#7bc0b6]",
    label: "Source module"
  },
  TEST: {
    bodyHex: "#4e3f27",
    topHex: "#9b7a43",
    emissiveHex: "#3a2d18",
    badgeClass: "border-[#c89b54]/45 bg-[#c89b54]/12 text-[#ddb36d]",
    label: "Test suite"
  },
  RESOURCES: {
    bodyHex: "#2d3741",
    topHex: "#556677",
    emissiveHex: "#1d262e",
    badgeClass: "border-[#707982]/45 bg-[#707982]/14 text-[#b7c0c9]",
    label: "Resources"
  },
  DOCS: {
    bodyHex: "#4b473e",
    topHex: "#8c8574",
    emissiveHex: "#2d2a23",
    badgeClass: "border-[#e8e3d5]/30 bg-[#e8e3d5]/10 text-[#e8e3d5]",
    label: "Documentation"
  },
  INFRA: {
    bodyHex: "#252b31",
    topHex: "#454f59",
    emissiveHex: "#171c20",
    badgeClass: "border-[#535e69]/45 bg-[#535e69]/16 text-[#9ba3ab]",
    label: "Infrastructure"
  },
  ROOT: {
    bodyHex: "#32373c",
    topHex: "#5b6269",
    emissiveHex: "#1e2226",
    badgeClass: "border-[#707982]/40 bg-[#707982]/14 text-[#c2c7cc]",
    label: "Repository root"
  }
};

export function getDistrictPalette(kind: DistrictKind): DistrictPalette {
  return DISTRICT_PALETTE[kind] ?? DISTRICT_PALETTE.ROOT;
}

export function sortDistrictsForIndex(districts: District[]): District[] {
  const rank: Record<DistrictKind, number> = {
    SOURCE: 0,
    TEST: 1,
    RESOURCES: 2,
    DOCS: 3,
    INFRA: 4,
    ROOT: 5
  };
  return [...districts].sort((a, b) => {
    const r = (rank[a.districtKind] ?? 9) - (rank[b.districtKind] ?? 9);
    if (r !== 0) return r;
    if (b.fileCount !== a.fileCount) return b.fileCount - a.fileCount;
    return a.districtKey.localeCompare(b.districtKey);
  });
}
