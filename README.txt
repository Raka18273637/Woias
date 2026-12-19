RAGDOLL PHYSICS - Forge 1.12.2 (client-side)

CARA BUILD (di PC)
1. Download Forge MDK 1.12.2 (14.23.5.2860) dari files.minecraftforge.net
2. Ekstrak MDK, hapus folder src bawaannya, salin folder src dari proyek ini.
3. Jalankan:  gradlew setupDecompWorkspace   lalu   gradlew build
4. Jar ada di build/libs/ -> taruh di folder mods Zalith Launcher (profil Forge 1.12.2).

CATATAN
- Mob/pemain berbentuk humanoid (ModelBiped): player, zombie, skeleton, dll.
- Batas ragdoll & umur: RagdollMod.java (MAX_RAGDOLLS, MAX_AGE).
