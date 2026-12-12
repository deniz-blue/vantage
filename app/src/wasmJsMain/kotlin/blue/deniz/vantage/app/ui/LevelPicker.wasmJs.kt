package blue.deniz.vantage.app.ui

import org.w3c.dom.HTMLDivElement

private fun removeLevelButtons(container: HTMLDivElement): Unit =
    js("{ container.querySelector('.vantage-map-levels')?.remove(); }")

private fun addLevelList(container: HTMLDivElement, accent: String, onAccent: String): Unit = js("""{
    const list = document.createElement('div');
    list.className = 'vantage-map-levels';
    list.setAttribute('role', 'radiogroup');
    list.style.setProperty('--vantage-accent', accent);
    list.style.setProperty('--vantage-on-accent', onAccent);
    container.appendChild(list);
}""")

private fun addLevelButton(container: HTMLDivElement, label: String, shown: Boolean, level: Int, onPick: (Int) -> Unit): Unit = js("""{
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = label;
    button.setAttribute('role', 'radio');
    button.setAttribute('aria-checked', String(shown));
    button.addEventListener('click', event => { event.stopPropagation(); onPick(level); });
    container.querySelector('.vantage-map-levels').appendChild(button);
}""")

internal fun showLevelPicker(
    container: HTMLDivElement,
    levels: List<Int>,
    shownLevel: Int,
    accent: String,
    onAccent: String,
    onPick: (Int) -> Unit,
) {
    removeLevelButtons(container)
    if (levels.isEmpty()) return
    addLevelList(container, accent, onAccent)
    for (level in levels) addLevelButton(container, levelLabel(level), level == shownLevel, level, onPick)
}
