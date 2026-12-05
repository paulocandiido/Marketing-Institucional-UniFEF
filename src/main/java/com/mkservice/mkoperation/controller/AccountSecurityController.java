package com.mkservice.mkoperation.controller;
import com.mkservice.mkoperation.service.AccountSecurityService;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/me/security")
public class AccountSecurityController {
    private final AccountSecurityService service;
    public AccountSecurityController(AccountSecurityService service){this.service=service;}
    @GetMapping public AccountSecurityService.Status status(){return service.status();}
    @PostMapping("/enrollment") public ResponseEntity<AccountSecurityService.Enrollment> begin(@RequestBody AccountSecurityService.Credentials credentials,HttpSession session){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.begin(credentials,session));}
    public record Code(String code){@Override public String toString(){return "Code[REDACTED]";}}
    @PostMapping("/activate") public ResponseEntity<AccountSecurityService.RecoveryCodes> activate(@RequestBody Code code,HttpSession session){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.activate(code.code(),session));}
    @PostMapping("/disable") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT) public void disable(@RequestBody AccountSecurityService.Credentials credentials){service.disable(credentials);}
    @PostMapping("/reauthenticate") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT) public void reauthenticate(@RequestBody AccountSecurityService.Credentials credentials,HttpSession session){service.reauthenticate(credentials,session);}
}
