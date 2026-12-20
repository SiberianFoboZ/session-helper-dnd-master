# SRD 5.1 · локальные материалы

[Все 768 документов](INDEX.md) · [Ссылки в приложении и перевод](../../docs/srd.md)

| Что нужно мастеру | Прямая ссылка |
|---|---|
| Проверить условие или эффект | [Спасброски](upstream/docs/rules/abilities/saving_throws.md), [Укрытие](upstream/docs/combat/cover.md), [Ослеплённое](upstream/docs/rules/conditions.md#ослеплённое) |
| Уточнить требование способности | [Плут → Скрытая атака](upstream/docs/character/classes/rogue.md#скрытая-атака) |
| Посмотреть чудовище | [Аболет в русском бестиарии](upstream/docs/gamemaster_rules/monstersa-z.md#аболет), [Aboleth](upstream/docs/gamemaster_rules/monsters/aboleth.md) |
| Перейти от предмета к заклинанию | [Wand of Fireballs](upstream/docs/gamemaster_rules/magic_items/wand_of_fireballs.md) → [Fireball](upstream/docs/spellcasting/spells/fireball.md) → [Спасброски](upstream/docs/rules/abilities/saving_throws.md) |

## Происхождение и авторы

Снимок [palikhov/srd-dnd-5e-ru, 07425b6](https://github.com/palikhov/srd-dnd-5e-ru/tree/07425b6e88e41e8b72868b87fccbd42c5bb2711d). В upstream сохранены исходные байты файлов. Указатель и примеры ссылок добавлены в Session Helper. Перевод сообщества «Киборги и Чародеи», организатор Антон Палихов. Полные сведения об участниках и исходные уведомления находятся в [README источника](upstream/README.md) и [списке авторов](upstream/docs/about-project.md).

This work includes material taken from the System Reference Document 5.1 (“SRD 5.1”) by Wizards of the Coast LLC and available at [https://dnd.wizards.com/resources/systems-reference-document](https://dnd.wizards.com/resources/systems-reference-document). The SRD 5.1 is licensed under the Creative Commons Attribution 4.0 International License available at [https://creativecommons.org/licenses/by/4.0/legalcode](https://creativecommons.org/licenses/by/4.0/legalcode).

Для перевода README источника указывает [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). В репозитории также есть [LICENSE.md](upstream/LICENSE.md), [OGL.md](upstream/OGL.md) и [уведомление отдельной сборки srd-md](upstream/srd-md/legal.md). В настройках [сайта источника](https://github.com/palikhov/srd-dnd-5e-ru/blob/07425b6e88e41e8b72868b87fccbd42c5bb2711d/mkdocs.yml) упоминается OGL. Перед публикацией адаптированных материалов сверить происхождение каждого набора и сохранить относящиеся к нему уведомления. Для своих изменений указывать авторов, дату, исходник и условия распространения.

## Состав и обновление

Взяты файлы с расширением .md в нижнем регистре из шести каталогов docs — adventuring, character, combat, gamemaster_rules, rules и spellcasting. Исключены два пустых файла magic_items.md и sentient_magical_items.md в корне gamemaster_rules, а также rules/leveling_up.md со ссылкой на Esper Genesis. Отдельные предметы в magic_items/ включены. Бинарные документы, сборки сайта и альтернативный комплект глав srd-md не переносились. Это выборка из репозитория, полнота относительно оригинала Wizards of the Coast не проверена.

При обновлении выбрать конкретный коммит, сверить изменения, авторство и переименования, зафиксировать новый SHA и обновить указатель командой `node rules/srd-5.1/index.mjs` из корня проекта. Проверка воспроизводимости — `node rules/srd-5.1/index.mjs --check`. Для запуска нужен Node.js 20.1 или новее. Внутренние ссылки в исходных документах сохранены как есть, часть рассчитана на сайт автора. Для навигации в репозитории использовать [локальный указатель](INDEX.md).
