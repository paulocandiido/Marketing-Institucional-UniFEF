package com.mkservice.mkoperation.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.UsernamePolicy;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class CreateUserRequest {

    @NotBlank
    @Size(max = 150)
    private String name;

    @NotBlank
    @Pattern(regexp = UsernamePolicy.INPUT_PATTERN)
    private String username;

    @NotBlank
    @Email
    @Size(max = 254)
    private String email;

    @NotNull
    private Role role;

    @NotBlank
    @Size(max = 72)
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String password;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
}
