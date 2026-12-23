package com.example.core

/**
 * Ready-to-paste Google Apps Script Web App helper for no-login Google Sheet reads & writes.
 */
object AppsScriptTemplate {
    val SETUP_STEPS: List<String> = listOf(
        "Open your Google Sheet → click Extensions → Apps Script, then delete any starter code and paste the script below.",
        "Click Deploy → New deployment → select Web app. Set 'Execute as: Me' and 'Who has access: Anyone', then click Deploy and approve.",
        "Copy the generated Web app URL (ends in /exec), paste it into the Script URL box above, and tap Test."
    )

    const val SCRIPT_CODE: String = """function doGet(e) {
  return handleRequest(e && e.parameter ? e.parameter : {});
}

function doPost(e) {
  var body = {};
  try {
    if (e && e.postData && e.postData.contents) {
      body = JSON.parse(e.postData.contents);
    }
  } catch (err) {
    return jsonOut({ ok: false, error: 'Invalid JSON: ' + err });
  }
  return handleRequest(body);
}

function handleRequest(req) {
  try {
    var ss = SpreadsheetApp.getActiveSpreadsheet();
    var sheet = ss.getSheets()[0];
    if (req.gid) {
      var targetGid = String(req.gid);
      var sheets = ss.getSheets();
      for (var i = 0; i < sheets.length; i++) {
        if (String(sheets[i].getSheetId()) === targetGid) {
          sheet = sheets[i];
          break;
        }
      }
    }

    var action = (req.action || 'read').toString();

    if (action === 'ping' || action === 'read') {
      var range = sheet.getDataRange();
      var values = range.getDisplayValues();
      return jsonOut({
        ok: true,
        sheetName: sheet.getName(),
        gid: String(sheet.getSheetId()),
        rows: values
      });
    }

    if (action === 'writeCell') {
      var row = parseInt(req.row, 10);
      var col = parseInt(req.col, 10); // 1-based
      if (!row || row < 1 || !col || col < 1) {
        return jsonOut({ ok: false, error: 'Invalid row or col' });
      }
      sheet.getRange(row, col).setValue(req.value !== undefined ? String(req.value) : '');
      return jsonOut({ ok: true, row: row, col: col });
    }

    if (action === 'writeCells') {
      var updates = req.updates || [];
      for (var u = 0; u < updates.length; u++) {
        var item = updates[u];
        var r = parseInt(item.row, 10);
        var c = parseInt(item.col, 10);
        if (r >= 1 && c >= 1) {
          sheet.getRange(r, c).setValue(item.value !== undefined ? String(item.value) : '');
        }
      }
      return jsonOut({ ok: true, count: updates.length });
    }

    return jsonOut({ ok: false, error: 'Unknown action: ' + action });
  } catch (err) {
    return jsonOut({ ok: false, error: String(err) });
  }
}

function jsonOut(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}"""
}
