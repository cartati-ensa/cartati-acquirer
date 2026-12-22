export type Category = 'epicerie' | 'soins' | 'artisanat';

export interface Product {
  id: string;
  name: string;
  description: string;
  priceCents: number;
  category: Category;
}

export const CATEGORIES: ReadonlyArray<{ id: Category; label: string; icon: 'bowl' | 'drop' | 'lantern' }> = [
  { id: 'epicerie', label: 'Épicerie', icon: 'bowl' },
  { id: 'soins', label: 'Soins', icon: 'drop' },
  { id: 'artisanat', label: 'Artisanat', icon: 'lantern' },
];

export const CATALOG: ReadonlyArray<Product> = [
  { id: 'P1', name: 'Café moulu 250 g', description: 'Arabica, torréfaction artisanale', priceCents: 4_550, category: 'epicerie' },
  { id: 'P2', name: 'Huile d’argan 100 ml', description: 'Pressée à froid, Souss', priceCents: 12_000, category: 'soins' },
  { id: 'P3', name: 'Tajine en terre cuite', description: 'Fait main, 28 cm', priceCents: 25_990, category: 'artisanat' },
  { id: 'P4', name: 'Tapis berbère', description: 'Laine nouée main, 120 × 180 cm', priceCents: 89_900, category: 'artisanat' },
  { id: 'P5', name: 'Thé vert à la menthe', description: 'Menthe nanah séchée, 200 g', priceCents: 3_500, category: 'epicerie' },
  { id: 'P6', name: 'Miel de thym 500 g', description: 'Récolté dans le Moyen Atlas', priceCents: 18_000, category: 'epicerie' },
  { id: 'P7', name: 'Ras el hanout 100 g', description: 'Mélange d’épices moulu au souk', priceCents: 2_900, category: 'epicerie' },
  { id: 'P8', name: 'Savon noir 250 g', description: 'À l’huile d’olive et eucalyptus', priceCents: 3_900, category: 'soins' },
  { id: 'P9', name: 'Eau de rose 200 ml', description: 'Distillée à Kelaat M’Gouna', priceCents: 4_900, category: 'soins' },
  { id: 'P10', name: 'Théière en métal argenté', description: 'Ciselée à Fès, 0,8 litre', priceCents: 32_000, category: 'artisanat' },
  { id: 'P11', name: 'Babouches en cuir', description: 'Cousues main, du 36 au 45', priceCents: 19_900, category: 'artisanat' },
  { id: 'P12', name: 'Lanterne en laiton', description: 'Ajourée à la main, 35 cm', priceCents: 27_500, category: 'artisanat' },
];

export function productById(id: string): Product | undefined {
  return CATALOG.find((p) => p.id === id);
}

/** Recherche sans tenir compte des accents ni de la casse : « theiere » trouve « Théière ». */
export function searchProducts(query: string, category: Category | null): Product[] {
  const words = plain(query).split(/\s+/).filter(Boolean);
  return CATALOG.filter((p) => {
    const text = plain(`${p.name} ${p.description}`);
    return (!category || p.category === category) && words.every((w) => text.includes(w));
  });
}

function plain(value: string): string {
  return value.normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/’/g, "'").toLowerCase();
}
