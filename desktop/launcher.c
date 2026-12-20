// Portable Windows launcher for the bundled desktop runtime (no PATH lookup).
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <wchar.h>
int WINAPI wWinMain(HINSTANCE instance, HINSTANCE previous, LPWSTR args, int show) {
    (void)instance; (void)previous; (void)args; (void)show;
    wchar_t folder[MAX_PATH], java[MAX_PATH];
    DWORD n=GetModuleFileNameW(NULL,folder,MAX_PATH);
    if (!n || n>=MAX_PATH || !wcsrchr(folder,L'\\')) return 1;
    *wcsrchr(folder,L'\\')=0;
    wchar_t command[]=L"javaw.exe -cp \"lib\\*\" io.github.robotou.remote.Assistant";
    STARTUPINFOW startup={0};
    startup.cb=sizeof startup;
    PROCESS_INFORMATION process={0};
    if (swprintf(java,MAX_PATH,L"%ls\\runtime\\bin\\javaw.exe",folder)>0 &&
        CreateProcessW(java,command,NULL,NULL,FALSE,0,NULL,folder,&startup,&process)) {
        CloseHandle(process.hThread);
        CloseHandle(process.hProcess);
        return 0;
    }
    MessageBoxW(NULL,L"Extract the entire Robotou folder before opening the assistant.",L"Robotou",MB_ICONERROR);
    return 1;
}
