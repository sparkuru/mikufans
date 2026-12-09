package im.majo.mikufans

internal fun updateHiddenSelections(previousHidden: Set<String>, visibleSelections: Map<String, Boolean>): Set<String> =
    updateCheckedSelections(previousHidden, visibleSelections.mapValues { !it.value })

internal fun updateCheckedSelections(previousSelected: Set<String>, visibleSelections: Map<String, Boolean>): Set<String> {
    val selected = previousSelected.toMutableSet()
    visibleSelections.forEach { (key, isChecked) ->
        if (isChecked) selected.add(key) else selected.remove(key)
    }
    return selected
}
