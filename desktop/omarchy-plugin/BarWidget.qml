import QtQuick
import qs.Ui

BarWidget {
  id: root
  moduleName: "mike.surface-touch"

  implicitWidth: button.implicitWidth
  implicitHeight: button.implicitHeight

  BarIconButton {
    id: button
    anchors.fill: parent
    bar: root.bar
    text: "󰌢"
    onPressed: function(mouseBtn) {
      if (!root.bar) return
      root.bar.run("/home/oparchy/.local/bin/surface-touch-toggle")
    }
  }
}
