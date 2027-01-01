// Petit lanceur pour l'exe portable Windows.
// Il contient l'application dans une archive zip et l'extrait au premier lancement
// dans %LOCALAPPDATA%\Ondes\app-1.0, puis lance Ondes.exe. Aucune installation.
using System;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Windows.Forms;

static class OndesLauncher
{
    [STAThread]
    static int Main(string[] args)
    {
        try
        {
            string baseDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Ondes");
            string appDir = Path.Combine(baseDir, "app-1.0");
            string exe = Path.Combine(Path.Combine(appDir, "Ondes"), "Ondes.exe");
            if (!File.Exists(exe))
            {
                string tmp = appDir + ".tmp";
                if (Directory.Exists(tmp)) Directory.Delete(tmp, true);
                Directory.CreateDirectory(tmp);
                using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream("OndesPayload.zip"))
                using (ZipArchive zip = new ZipArchive(s, ZipArchiveMode.Read))
                {
                    foreach (ZipArchiveEntry e in zip.Entries)
                    {
                        string rel = e.FullName.Replace('/', Path.DirectorySeparatorChar);
                        string dest = Path.Combine(tmp, rel);
                        if (string.IsNullOrEmpty(e.Name))
                        {
                            Directory.CreateDirectory(dest);
                            continue;
                        }
                        Directory.CreateDirectory(Path.GetDirectoryName(dest));
                        e.ExtractToFile(dest, true);
                    }
                }
                if (Directory.Exists(appDir)) Directory.Delete(appDir, true);
                Directory.Move(tmp, appDir);
            }
            ProcessStartInfo psi = new ProcessStartInfo(exe);
            psi.WorkingDirectory = Path.GetDirectoryName(exe);
            psi.UseShellExecute = false;
            if (args != null && args.Length > 0) psi.Arguments = string.Join(" ", QuoteArgs(args));
            Process.Start(psi);
            return 0;
        }
        catch (Exception ex)
        {
            MessageBox.Show("Impossible de lancer Ondes.\n\n" + ex.Message, "Ondes",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 1;
        }
    }

    static string[] QuoteArgs(string[] args)
    {
        string[] outArgs = new string[args.Length];
        for (int i = 0; i < args.Length; i++)
        {
            string a = args[i];
            if (a.IndexOf(' ') >= 0 || a.IndexOf('"') >= 0)
                outArgs[i] = "\"" + a.Replace("\"", "\\\"") + "\"";
            else
                outArgs[i] = a;
        }
        return outArgs;
    }
}
