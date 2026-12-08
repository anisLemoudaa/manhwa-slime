-- Add the ten animated profile frames from the supplied Lottie catalog.
-- Fire Frame is retired and must no longer be purchasable.

update public.shop_items
   set active = false,
       featured = false,
       updated_at = now()
 where id = 'frame_fire';

alter table public.shop_items
    drop constraint if exists shop_items_rarity_check;
alter table public.shop_items
    add constraint shop_items_rarity_check
    check (
        rarity is null
        or rarity in (
            'common', 'popular', 'rare', 'epic', 'legendary', 'exclusive', 'new',
            'Rare', 'Epic', 'Mythic', 'Legendary'
        )
    );

insert into public.shop_items (
    id, item_type, name, description, price_coins, payload, rarity, badge_label, active, featured, sort_order
)
values
    ('02_ice', 'profile_frame', 'إطار الجليد', 'إطار جليدي متحرك حول الصورة الشخصية.', 100,
        '{"frame_id":"02_ice","asset_ref":"frame_02_ice","name_en":"Ice Frame","inner":99.0,"duration_seconds":10.5}', 'Rare', 'نادر', true, false, 70),
    ('03_dark_energy', 'profile_frame', 'إطار الطاقة المظلمة', 'طاقة مظلمة متحركة تحيط بالصورة الشخصية.', 150,
        '{"frame_id":"03_dark_energy","asset_ref":"frame_03_dark_energy","name_en":"Dark Energy Frame","inner":98.5,"duration_seconds":22.0}', 'Epic', 'ملحمي', true, false, 80),
    ('04_king', 'profile_frame', 'إطار الملك', 'إطار ملكي متحرك بتفاصيل ذهبية متألقة.', 300,
        '{"frame_id":"04_king","asset_ref":"frame_04_king","name_en":"King Frame","inner":99.8,"duration_seconds":8.4}', 'Mythic', 'أسطوري', true, false, 90),
    ('05_galaxy', 'profile_frame', 'إطار المجرة', 'مجرة متحركة ومدار كوني حول الصورة الشخصية.', 250,
        '{"frame_id":"05_galaxy","asset_ref":"frame_05_galaxy","name_en":"Galaxy Frame","inner":100.3,"duration_seconds":19.5}', 'Legendary', 'أسطوري', true, false, 100),
    ('06_samurai', 'profile_frame', 'إطار الساموراي المطوّر', 'روح ساموراي متحركة حول الصورة الشخصية.', 200,
        '{"frame_id":"06_samurai","asset_ref":"frame_06_samurai","name_en":"Samurai Soul","inner":99.3,"duration_seconds":11.0}', 'Epic', 'ملحمي', true, false, 110),
    ('07_heavenly_dragon', 'profile_frame', 'ختم التنين السماوي', 'ختم تنين سماوي متحرك حول الصورة الشخصية.', 400,
        '{"frame_id":"07_heavenly_dragon","asset_ref":"frame_07_heavenly_dragon","name_en":"Heavenly Dragon Seal","inner":102.4,"duration_seconds":12.0}', 'Legendary', 'أسطوري', true, false, 120),
    ('08_path_of_immortals', 'profile_frame', 'مسار الخالدين', 'مسار متحرك مستوحى من الخالدين حول الصورة الشخصية.', 450,
        '{"frame_id":"08_path_of_immortals","asset_ref":"frame_08_path_of_immortals","name_en":"Path of Immortals","inner":99.7,"duration_seconds":42.0}', 'Legendary', 'أسطوري', true, false, 130),
    ('09_emperors_sword', 'profile_frame', 'سيف الإمبراطور', 'سيف إمبراطوري متحرك يحرس الصورة الشخصية.', 500,
        '{"frame_id":"09_emperors_sword","asset_ref":"frame_09_emperors_sword","name_en":"Emperor’s Sword","inner":104.3,"duration_seconds":12.0}', 'Mythic', 'أسطوري', true, false, 140),
    ('10_shadow_monarch', 'profile_frame', 'عرش ملك الظلال', 'عرش ظلال متحرك حول الصورة الشخصية.', 550,
        '{"frame_id":"10_shadow_monarch","asset_ref":"frame_10_shadow_monarch","name_en":"Shadow Monarch Throne","inner":98.3,"duration_seconds":30.0}', 'Mythic', 'أسطوري', true, false, 150),
    ('11_hunter_system', 'profile_frame', 'نظام الصياد الأسطوري', 'نظام صياد متحرك بتأثيرات أسطورية حول الصورة الشخصية.', 350,
        '{"frame_id":"11_hunter_system","asset_ref":"frame_11_hunter_system","name_en":"Legendary Hunter System","inner":101.4,"duration_seconds":12.0}', 'Epic', 'ملحمي', true, false, 160)
on conflict (id) do update set
    item_type = excluded.item_type,
    name = excluded.name,
    description = excluded.description,
    price_coins = excluded.price_coins,
    payload = excluded.payload,
    rarity = excluded.rarity,
    badge_label = excluded.badge_label,
    active = excluded.active,
    featured = excluded.featured,
    sort_order = excluded.sort_order,
    updated_at = now();
